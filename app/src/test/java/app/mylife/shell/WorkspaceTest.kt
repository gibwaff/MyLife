package app.mylife.shell

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WorkspaceTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val first = """{"panel":["tasks","notes"],"active":"notes"}"""
    private val changed = """{"panel":["notes"],"active":"library"}"""

    @Test fun panelAndHistorySurviveReopenAndRestore() {
        val db = Workspace(context)
        db.savePanel(first, "", "")
        db.savePanel(changed, "remove", "tasks")
        val backup = db.archive(1000)
        db.close()
        val reopened = Workspace(context)
        try {
            assertEquals(backup,reopened.archive(1000))
            reopened.savePanel(first,"add","tasks")
            reopened.importArchive(backup)
            assertEquals(changed,reopened.panel())
            assertEquals(backup,reopened.archive(1000))
        } finally { reopened.close() }
    }

    @Test fun oldFormatsStillRestore() {
        val store=Workspace(context)
        try {
            store.savePanel(first,"","")
            val envelope=JSONObject(store.archive())
            for(format in 1..2) {
                val data=JSONObject(envelope.getString("payload"))
                data.remove("exportedAt")
                if(format==1) data.remove("moduleValues") else data.put("moduleValues",org.json.JSONArray())
                val raw=data.toString()
                envelope.put("format",format).put("payload",raw).put("sha256",MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).hex())
                store.savePanel(changed,"","")
                store.importArchive(envelope.toString())
                assertEquals(first,store.panel())
            }
        } finally {store.close()}
    }

    @Test fun malformedImportRollsBackIncludingEarlierRows() {
        val reopened = Workspace(context)
        try {
            reopened.savePanel(first,"","")
            reopened.savePanel(changed,"remove","tasks")
            val before = reopened.archive(1000)
            val envelope = JSONObject(before)
            val payload = JSONObject(envelope.getString("payload"))
            val rows = payload.getJSONArray("records")
            rows.put(rows.getJSONObject(0))
            val invalid = payload.toString()
            envelope.put("payload", invalid).put("sha256", MessageDigest.getInstance("SHA-256").digest(invalid.toByteArray()).hex())
            assertTrue(runCatching { reopened.importArchive(envelope.toString()) }.isFailure)
            assertEquals(before,reopened.archive(1000))
        } finally { reopened.close() }
    }
}
