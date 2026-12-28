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
        val backup = db.archive()
        db.close()
        val reopened = Workspace(context)
        try {
            assertEquals(backup,reopened.archive())
            reopened.savePanel(first,"add","tasks")
            reopened.importArchive(backup)
            assertEquals(changed,reopened.panel())
            assertEquals(backup,reopened.archive())
        } finally { reopened.close() }
    }

    @Test fun malformedImportRollsBackIncludingEarlierRows() {
        val reopened = Workspace(context)
        try {
            reopened.savePanel(first,"","")
            reopened.savePanel(changed,"remove","tasks")
            val before = reopened.archive()
            val envelope = JSONObject(before)
            val payload = JSONObject(envelope.getString("payload"))
            val rows = payload.getJSONArray("records")
            rows.put(rows.getJSONObject(0))
            val invalid = payload.toString()
            envelope.put("payload", invalid).put("sha256", MessageDigest.getInstance("SHA-256").digest(invalid.toByteArray()).hex())
            assertTrue(runCatching { reopened.importArchive(envelope.toString()) }.isFailure)
            assertEquals(before,reopened.archive())
        } finally { reopened.close() }
    }
}
