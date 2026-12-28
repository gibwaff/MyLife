package app.mylife.shell

import android.content.SharedPreferences
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal data class GitHubAsset(val url: URI, val size: Long)
internal class GitHubChannel(
    private val prefs: SharedPreferences,
    private val open: (URI) -> HttpsURLConnection = { it.toURL().openConnection() as HttpsURLConnection }
) {
    companion object {
        fun validRepo(value: String): Boolean {
            val parts = value.split('/')
            return parts.size == 2 && parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}")) &&
                parts[1].matches(Regex("[A-Za-z0-9_.-]{1,100}")) && parts[1] !in listOf(".", "..")
        }

        fun redirect(current: URI, location: String): URI {
            val next = current.resolve(location)
            require(next.scheme == "https" && next.port in listOf(-1,443) && next.rawUserInfo == null &&
                next.fragment == null && next.host in setOf("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")) {
                "GitHub вернул недопустимый адрес файла"
            }
            return next
        }

        fun assets(repo: String, data: JSONObject): Map<String,GitHubAsset> {
            require(validRepo(repo) && !data.getBoolean("draft") && !data.getBoolean("prerelease")) { "Требуется стабильный выпуск" }
            val tag = data.getString("tag_name")
            require(tag.matches(Regex("v[A-Za-z0-9._-]{1,48}"))) { "Неподдерживаемый тег выпуска" }
            val files = data.getJSONArray("assets")
            val result = mutableMapOf<String,GitHubAsset>()
            for (i in 0 until files.length()) {
                val asset = files.getJSONObject(i)
                val name = asset.getString("name")
                if (name != "manifest.json" && !name.endsWith(".apk")) continue
                require(name == "manifest.json" || name.matches(Regex("MyLife-[1-9][0-9]*[.]apk"))) { "Неверное имя APK" }
                val url = URI(asset.getString("browser_download_url"))
                val parts = url.rawPath.split('/')
                require(url.scheme == "https" && url.rawAuthority == "github.com" && url.rawQuery == null &&
                    url.fragment == null && parts.size == 7 && (parts[1]+"/"+parts[2]).equals(repo,true) &&
                    parts.drop(3) == listOf("releases","download",tag,name) && asset.getString("state") == "uploaded")
                    { "Вложение не принадлежит выбранному выпуску" }
                require(result.put(name,GitHubAsset(url,asset.getLong("size"))) == null) { "Повторяющееся вложение" }
            }
            require(result.size == 2 && result.containsKey("manifest.json")) { "В выпуске требуются manifest.json и один APK MyLife" }
            return result
        }
    }

    private fun connect(url: URI): HttpsURLConnection = open(url).apply {
        instanceFollowRedirects = false
        connectTimeout = 15000
        readTimeout = 30000
        useCaches = false
        setRequestProperty("User-Agent","MyLife-Android")
    }

    fun <T> readAsset(url: URI, consume: (InputStream) -> T): T {
        require(url.scheme == "https" && url.rawAuthority == "github.com")
        var current = url
        repeat(6) {
            val c = connect(current)
            try {
                when (val code = c.responseCode) {
                    200 -> return c.inputStream.use(consume)
                    301,302,303,307,308 -> current = redirect(current, requireNotNull(c.getHeaderField("Location")))
                    else -> throw IOException("Файл выпуска недоступен (HTTP $code)")
                }
            } finally { c.disconnect() }
        }
        throw IOException("Слишком много перенаправлений GitHub")
    }

    fun latest(repo: String): Pair<JSONObject, GitHubAsset> {
        require(validRepo(repo)) { "Введите репозиторий в формате owner/repo" }
        val now = System.currentTimeMillis()
        val until = prefs.getLong("limitUntil",0)
        require(now >= until) { "Лимит GitHub. Повторите после ${java.util.Date(until)}" }
        val c = connect(URI("https://api.github.com/repos/$repo/releases/latest"))
        val cached = prefs.getString("json:$repo",null)
        val data = try {
            c.setRequestProperty("Accept","application/vnd.github+json")
            if (cached != null) prefs.getString("etag:$repo",null)?.let { c.setRequestProperty("If-None-Match",it) }
            when(val code = c.responseCode) {
                200 -> {
                    val raw = c.inputStream.use { it.limitedBytes(512 * 1024).toString(Charsets.UTF_8) }
                    val json = JSONObject(raw)
                    assets(repo,json)
                    prefs.edit().putString("json:$repo",raw).putString("etag:$repo",c.getHeaderField("ETag")).apply()
                    json
                }
                304 -> JSONObject(requireNotNull(cached))
                404 -> error("Публичный репозиторий или стабильный выпуск не найден")
                403,429 -> {
                    val retry = c.getHeaderField("Retry-After")?.toLongOrNull()?.let { now + it * 1000 }
                    val reset = c.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()?.times(1000)
                    val waitUntil = retry ?: reset ?: now + 60000
                    prefs.edit().putLong("limitUntil",waitUntil).apply()
                    throw IOException("GitHub ограничил запросы до ${java.util.Date(waitUntil)}")
                }
                else -> throw IOException("GitHub API вернул HTTP $code")
            }
        } finally { c.disconnect() }
        val files = assets(repo,data)
        val manifest = files.getValue("manifest.json")
        require(manifest.size in 1..65536L)
        val meta = JSONObject(readAsset(manifest.url) { it.limitedBytes(65536).toString(Charsets.UTF_8) })
        val apk = "MyLife-${meta.getInt("versionCode")}.apk"
        val file = requireNotNull(files[apk]) { "Вложение APK не соответствует версии манифеста" }
        require(meta.getString("apkUrl") == apk && file.size == meta.getLong("size"))
        return meta to file
    }
}
