package app.mylife.shell

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

data class Release(val code: Int, val name: String, val changes: String, val file: URI, val size: Long, val hash: String, val github: Boolean = false)

internal fun InputStream.limitedBytes(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        require(output.size() + n <= limit) { "Файл слишком большой" }
        output.write(buffer, 0, n)
    }
    return output.toByteArray()
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

class ReleaseFeed(private val context: Context) {
    val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val github = GitHubChannel(context.getSharedPreferences("github-http",Context.MODE_PRIVATE))
    val address get() = prefs.getString("feed", context.getString(R.string.default_repository)).orEmpty()
    val installed get() = context.packageManager.getPackageInfo(context.packageName, 0)
    val directory get() = File(context.cacheDir, "updates").apply { mkdirs() }

    fun setAddress(value: String) {
        val source = value.trim()
        if (!GitHubChannel.validRepo(source)) {
            val uri = URI(source)
            require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
                uri.rawQuery == null && uri.fragment == null) { "Введите owner/repo или HTTPS-адрес манифеста" }
        }
        latest(source)
        if (source != address) prefs.edit().clear().putString("feed", source).apply()
    }

    private fun <T> read(url: URI, consume: (InputStream) -> T): T {
        val connection = url.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.useCaches = false
            if (connection.responseCode != 200) throw IOException("Сервер вернул HTTP ${connection.responseCode}")
            return connection.inputStream.use(consume)
        } finally { connection.disconnect() }
    }

    fun latest(source: String = address): Release? {
        val isGitHub = GitHubChannel.validRepo(source)
        val remote = if (isGitHub) github.latest(source) else null
        val origin = URI(source)
        val meta = remote?.first ?: JSONObject(read(origin) { it.limitedBytes(64 * 1024).toString(Charsets.UTF_8) })
        require(meta.getInt("format") == 1 && meta.getString("applicationId") == context.packageName) { "Неподходящий манифест" }
        val code = meta.getInt("versionCode")
        if (code <= installed.versionCode) return null
        require(meta.getInt("minSdk") <= Build.VERSION.SDK_INT) { "Выпуск требует более новой версии Android" }
        val file = remote?.second?.url ?: origin.resolve(meta.getString("apkUrl"))
        if (!isGitHub) require(file.scheme == "https" && file.host.equals(origin.host, true) && file.port == origin.port && file.userInfo == null) { "Недопустимый адрес APK" }
        val size = meta.getLong("size")
        val hash = meta.getString("sha256").lowercase()
        require(size in 1..268435456L && hash.matches(Regex("[0-9a-f]{64}"))) { "Неверные параметры APK" }
        return Release(code, meta.getString("versionName"), meta.getString("changes"), file, size, hash, isGitHub)
    }

    fun download(release: Release, progress: (Int) -> Unit): File {
        val temp = File.createTempFile("download-", ".part", directory)
        val target = File(directory, "${release.code}-${release.hash}.apk")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0L
            var percent = -1
            val copy: (InputStream) -> Unit = { input ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException()
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        require(count <= release.size) { "Размер загрузки превышен" }
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        val current = (100 * count / release.size).toInt()
                        if (current != percent) { progress(current); percent = current }
                    }
                }
            }
            if (release.github) github.readAsset(release.file, copy) else read(release.file, copy)
            require(count == release.size && digest.digest().hex() == release.hash) { "APK не прошёл проверку целостности" }
            verifyPackage(temp, release)
            check(temp.renameTo(target)) { "Не удалось сохранить APK" }
            return target
        } finally { temp.delete() }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(file: File, release: Release) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val apk = requireNotNull(pm.getPackageArchiveInfo(file.path, flags)) { "APK не читается" }
        val local = pm.getPackageInfo(context.packageName, flags)
        fun signers(info: android.content.pm.PackageInfo) = if (Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners?.toSet() else info.signatures?.toSet()
        val trusted = signers(local)
        require(apk.packageName == local.packageName && apk.versionCode == release.code &&
            apk.versionCode > local.versionCode && !trusted.isNullOrEmpty() && signers(apk) == trusted) {
            "Пакет, версия или подпись несовместимы с установленным MyLife"
        }
    }
}
