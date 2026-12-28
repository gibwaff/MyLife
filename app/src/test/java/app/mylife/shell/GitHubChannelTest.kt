package app.mylife.shell

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.URI
import javax.net.ssl.HttpsURLConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class GitHubChannelTest {
    private val repo = "Example/MyLife"
    private val manifest = """{"versionCode":5,"apkUrl":"MyLife-5.apk","size":12}"""
    private val root = "https://github.com/$repo/releases/download/v0.4"
    private fun release(): JSONObject {
        val assets = JSONArray()
        for ((name,size) in listOf("manifest.json" to manifest.length,"MyLife-5.apk" to 12)) {
            assets.put(JSONObject().put("name",name).put("size",size).put("state","uploaded")
                .put("browser_download_url","$root/$name"))
        }
        return JSONObject().put("tag_name","v0.4").put("draft",false).put("prerelease",false).put("assets",assets)
    }

    private fun response(uri: URI, status: Int, body: String, headers: Map<String,String> = emptyMap()) =
        object : HttpsURLConnection(uri.toURL()) {
            override fun connect() {}
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun getResponseCode() = status
            override fun getInputStream() = body.byteInputStream()
            override fun getHeaderField(name: String) = headers[name]
            override fun getCipherSuite() = "test"
            override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
            override fun getServerCertificates() = emptyArray<java.security.cert.Certificate>()
        }

    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("github",Context.MODE_PRIVATE)

    @Test fun resolvesManifestAndApkFromPinnedTagAcross304() {
        var count = 0
        val client = GitHubChannel(prefs) { uri ->
            when (uri.host) {
                "api.github.com" -> if (count++ == 0) response(uri,200,release().toString(),mapOf("ETag" to "test"))
                    else response(uri,304,"")
                "github.com" -> response(uri,302,"",mapOf("Location" to "https://release-assets.githubusercontent.com/download?sig=temp"))
                else -> response(uri,200,manifest)
            }
        }
        repeat(2) { assertEquals("$root/MyLife-5.apk",client.latest(repo).second.url.toString()) }
        assertEquals(2,count)
    }
    @Test fun rejectsDraftMissingAssetsAndDifferentRepo() {
        val other = release()
        other.getJSONArray("assets").getJSONObject(0).put("browser_download_url",root.replace(repo,"Example/Other")+"/manifest.json")
        for (invalid in listOf(other,release().put("draft",true),release().put("prerelease",true),release().put("assets",JSONArray()))) {
            assertThrows(IllegalArgumentException::class.java) { GitHubChannel.assets(repo,invalid) }
        }
        assertFalse(GitHubChannel.validRepo("example/.."))
    }
    @Test fun limitsRedirectsAndRejectsForeignAuthority() {
        val uri = URI("$root/manifest.json")
        for (location in listOf("http://github.com/x","https://github.com.fake.test/x","https://x@github.com/x","https://github.com:8000/x")) {
            assertThrows(IllegalArgumentException::class.java) { GitHubChannel.redirect(uri,location) }
        }
        var requests = 0
        val client = GitHubChannel(prefs) { requests++; response(it,302,"",mapOf("Location" to uri.toString())) }
        assertThrows(java.io.IOException::class.java) { client.readAsset(uri) { it.read() } }
        assertEquals(6,requests)
    }
    @Test fun throttledChecksWaitWithoutRequestingAgain() {
        var requests = 0
        val client = GitHubChannel(prefs) { requests++; response(it,429,"",mapOf("Retry-After" to "60")) }
        repeat(2) { assertTrue(runCatching { client.latest(repo) }.isFailure) }
        assertEquals(1,requests)
    }
}
