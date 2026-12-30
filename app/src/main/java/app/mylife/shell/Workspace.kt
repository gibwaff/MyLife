package app.mylife.shell

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Panel and module records share a transaction during import and configuration changes. */
class Workspace(context: Context) : SQLiteOpenHelper(context, "workspace.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE today_sources(module TEXT NOT NULL, owner TEXT NOT NULL, PRIMARY KEY(module,owner))")
        createModuleTables(db)
        db.execSQL("CREATE TABLE settings(id INTEGER PRIMARY KEY CHECK(id=1), panel TEXT NOT NULL)")
        db.execSQL("CREATE TABLE records(id TEXT PRIMARY KEY NOT NULL, module TEXT NOT NULL, moment INTEGER NOT NULL, value TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createModuleTables(db)
        if (oldVersion < 3) db.execSQL("CREATE TABLE today_sources(module TEXT NOT NULL, owner TEXT NOT NULL, PRIMARY KEY(module,owner))")
    }

    private fun validatePanel(raw: String): String {
        require(raw.length <= 2048)
        val data = JSONObject(raw)
        val ids = data.getJSONArray("panel")
        require(ids.length() <= 6)
        val entries = (0 until ids.length()).map { ids.getString(it) }
        require(entries.distinct().size == entries.size && entries.all { validId(it) && it != "library" })
        require(data.getString("active") in entries + "library")
        return data.toString()
    }
    private fun validId(id: String) = id.matches(Regex("[a-zA-Z0-9_.-]{1,80}"))
    fun panel(): String? = readableDatabase.rawQuery("SELECT panel FROM settings WHERE id=1", null).use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    @Synchronized fun savePanel(raw: String, action: String, module: String) {
        val panel = validatePanel(raw)
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (panel != panel()) {
                db.execSQL("INSERT OR REPLACE INTO settings VALUES(1,?)", arrayOf(panel))
                if (action in setOf("add","remove","up","down","move") && validId(module))
                    record(db, UUID.randomUUID().toString(), module, System.currentTimeMillis(), JSONObject().put("action", action).toString())
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    private fun record(db: SQLiteDatabase, id: String, module: String, moment: Long, value: String) {
        val row = ContentValues().apply { put("id",id); put("module",module); put("moment",moment); put("value",value) }
        db.insertOrThrow("records", null, row)
    }
    fun recent(): String = readableDatabase.rawQuery("SELECT module,moment,value FROM records ORDER BY moment DESC LIMIT 50",null).use { rows ->
        val verbs = mapOf("add" to "Добавлен", "remove" to "Убран", "move" to "Изменён порядок", "up" to "Перемещён выше", "down" to "Перемещён ниже")
        val dates = java.text.DateFormat.getDateTimeInstance()
        buildString {
            while (rows.moveToNext()) {
                val value = JSONObject(rows.getString(2))
                appendLine(dates.format(java.util.Date(rows.getLong(1))))
                appendLine("${verbs[value.optString("action")] ?: "Запись"} · ${rows.getString(0)}\n")
            }
        }.ifBlank { "Журнал пока пуст" }
    }
    private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).hex()
    @Synchronized fun archive(exportedAt:Long=System.currentTimeMillis()): String {
        val records = JSONArray()
        readableDatabase.rawQuery("SELECT id,module,moment,value FROM records ORDER BY id", null).use { row ->
            while (row.moveToNext()) records.put(JSONObject().put("id", row.getString(0)).put("module",row.getString(1))
                .put("moment", row.getLong(2)).put("value",JSONObject(row.getString(3))))
        }
        val sources = JSONArray()
        readableDatabase.rawQuery("SELECT module,owner FROM today_sources ORDER BY module,owner",null).use {
            while(it.moveToNext()) sources.put(JSONObject().put("module",it.getString(0)).put("owner",it.getString(1)))
        }
        val payload = JSONObject().put("todaySources",sources).put("exportedAt",exportedAt).put("panel",JSONObject(requireNotNull(panel()))).put("records",records).put("moduleValues",moduleBackup(readableDatabase)).toString()
        return JSONObject().put("format",4).put("app","app.mylife.shell").put("sha256",digest(payload)).put("payload",payload).toString()
    }
    internal fun archivePayload(raw: String): JSONObject {
        val envelope = JSONObject(raw)
        require(envelope.getInt("format") in 1..4 && envelope.getString("app")=="app.mylife.shell") { "Неизвестный формат копии" }
        val payload = envelope.getString("payload")
        require(digest(payload)==envelope.getString("sha256")) { "Копия повреждена" }
        return JSONObject(payload)
    }
    @Synchronized fun importArchive(raw: String) {
        val data=archivePayload(raw)
        val format=JSONObject(raw).getInt("format")
        val panel = validatePanel(data.getJSONObject("panel").toString())
        val records = data.getJSONArray("records")
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("today_sources",null,null)
            if(format>=4) for(source in data.getJSONArray("todaySources").objects()) {
                val module=source.getString("module")
                val owner=source.getString("owner")
                require(moduleId.matches(module) && owner.length in 1..160)
                db.execSQL("INSERT INTO today_sources VALUES(?,?)",arrayOf(module,owner))
            }
            if (format>=2) restoreModuleBackup(db,data.getJSONArray("moduleValues"))
            db.execSQL("DELETE FROM records")
            db.execSQL("INSERT OR REPLACE INTO settings VALUES(1,?)",arrayOf(panel))
            for (i in 0 until records.length()) {
                val row = records.getJSONObject(i)
                val id = row.getString("id")
                val module = row.getString("module")
                require(id.isNotBlank() && id.length <= 100 && validId(module))
                record(db,id,module,row.getLong("moment"),row.getJSONObject("value").toString())
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
