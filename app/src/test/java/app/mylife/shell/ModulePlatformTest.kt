package app.mylife.shell

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE)
class ModulePlatformTest {
    private val context get()=RuntimeEnvironment.getApplication()
    private val id="example.habits"
    private val assets=sequenceOf(File("src/main/assets/catalog"),File("app/src/main/assets/catalog")).first { it.exists() }
    private val item get()=JSONArray(File(assets,"index.json").readText()).getJSONObject(0)
    private fun call(store:Workspace, namespace:String, method:String, key:String, value:Any?=null):Any =
        moduleCall(store.writableDatabase,namespace,"storage."+method,JSONObject().put("key",key).put("value",value))
    private fun release(code:Int,schema:Int,steps:JSONArray): Pair<JSONObject,ByteArray> {
        val metadata=item
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            ZipInputStream(File(assets,"habits.mylife").inputStream()).use { input ->
                while(true) {
                    val entry=input.nextEntry ?: break
                    val raw=input.readBytes()
                    zip.putNextEntry(ZipEntry(entry.name))
                    if(entry.name=="manifest.json") {
                        val manifest=JSONObject(raw.toString(Charsets.UTF_8)).put("versionCode",code).put("dataSchema",schema)
                            .put("migrations",JSONObject().put(schema.toString(),steps))
                        zip.write(manifest.toString().toByteArray())
                    } else zip.write(raw)
                    zip.closeEntry()
                }
            }
        }
        val raw=out.toByteArray()
        metadata.put("versionCode",code).put("dataSchema",schema).put("sha256",hashBytes(raw)).put("size",raw.size)
        return metadata to raw
    }
    @Test fun upgradeIsAtomicAndRemovalKeepsOrErasesOwnData() {
        val store=Workspace(context)
        val repo=ModuleRepository(context,store)
        val raw=File(assets,"habits.mylife").readBytes()
        repo.installVerified(item,raw)
        store.savePanel("""{"panel":["example.habits"],"active":"library"}""","","")
        call(store,id,"put","old",42)
        call(store,id,"put","b",7)
        assertSame(JSONObject.NULL,call(store,"other.example","get","old"))
        val snapshot=store.archive()
        val collision=JSONArray("""[{"from":"old","to":"x"},{"from":"b","to":"x"}]""")
        val bad=release(2,2,collision)
        assertTrue(runCatching { repo.installVerified(bad.first,bad.second) }.isFailure)
        assertEquals(42,call(store,id,"get","old"))
        assertEquals(1,repo.installed().getJSONObject(0).getInt("versionCode"))
        assertTrue(runCatching { repo.installVerified(item.put("sha256","0".repeat(64)),raw) }.isFailure)
        val good=release(2,2,JSONArray("""[{"from":"old","to":"x"}]"""))
        repo.installVerified(good.first,good.second)
        assertEquals(42,call(store,id,"get","x"))
        assertTrue(runCatching { repo.installVerified(item,raw) }.isFailure)
        call(store,id,"delete","x")
        store.importArchive(snapshot)
        assertEquals(42,call(store,id,"get","x"))
        repo.uninstall(id,false)
        repo.installVerified(good.first,good.second)
        assertEquals(42,call(store,id,"get","x"))
        repo.uninstall(id,true)
        assertSame(JSONObject.NULL,call(store,id,"get","x"))
        assertTrue(runCatching {call(store,id,"put","big","a".repeat(262145))}.isFailure)
        store.close()
    }
    @Test fun rejectedIndexKeepsCacheAndRememberedPackageOwner() {
        val store=Workspace(context)
        try {
            val repo=ModuleRepository(context,store)
            val prefs=context.getSharedPreferences("module-catalog",0)
            val origin="https://github.com/original/module"
            fun listing(source:String)=item.put("id","original.module").put("sourceUrl",source)
                .put("url","$source/releases/download/v1/test.mylife")
            val valid=listing(origin)
            val duplicate=JSONArray().put(valid).put(valid)
            assertTrue(runCatching {repo.acceptIndex("a/list",duplicate)}.isFailure)
            assertEquals(0L,repo.lastRefresh)
            repo.acceptIndex("a/list",JSONArray().put(valid))
            val saved=prefs.getString("index",null)
            val updated=repo.lastRefresh
            assertTrue(runCatching {repo.acceptIndex("b/list",duplicate)}.isFailure)
            assertEquals(saved,prefs.getString("index",null))
            assertEquals(updated,repo.lastRefresh)
            assertEquals("a/list",repo.repo)
            store.writableDatabase.execSQL("INSERT INTO modules(id,author) VALUES(?,?)",arrayOf("original.module",origin))
            repo.acceptIndex("a/list",JSONArray())
            assertTrue(runCatching {repo.acceptIndex("b/list",JSONArray().put(listing("https://github.com/other/module")))}.isFailure)
            assertEquals("a/list",repo.repo)
            repo.acceptIndex("a/list",JSONArray().put(valid))
        } finally {store.close()}
    }

    @Test fun truncatedArchiveFailsValidation() {
        val raw=File(assets,"habits.mylife").readBytes()
        assertTrue(runCatching { unpack(raw.copyOf(raw.size-1),context.cacheDir) }.isFailure)
    }
}