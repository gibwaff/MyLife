package app.mylife.shell

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

internal fun createModuleTables(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE modules(id TEXT PRIMARY KEY, author TEXT NOT NULL, manifest TEXT, hash TEXT, schema INTEGER NOT NULL DEFAULT 1)")
    db.execSQL("CREATE TABLE module_values(module TEXT, key TEXT, value TEXT NOT NULL, PRIMARY KEY(module,key))")
}

internal fun moduleCall(db: SQLiteDatabase, module: String, method: String, p: JSONObject): Any {
    if (method == "storage.list") {
        val after = p.optString("after","")
        val limit = p.optInt("limit",50).coerceIn(1,100)
        return JSONArray().apply {
            db.rawQuery("SELECT key FROM module_values WHERE module=? AND key>? ORDER BY key LIMIT ?",arrayOf(module,after,limit.toString())).use {
                while (it.moveToNext()) put(it.getString(0))
            }
        }
    }
    val key = p.getString("key")
    require(key.matches(Regex("[A-Za-z0-9._-]{1,120}"))) { "Неверный ключ" }
    val args = arrayOf(module,key)
    when(method) {
        "storage.get" -> return db.rawQuery("SELECT value FROM module_values WHERE module=? AND key=?",args).use {
            if(it.moveToFirst()) JSONArray(it.getString(0)).get(0) else JSONObject.NULL
        }
        "storage.delete" -> db.delete("module_values","module=? AND key=?",args)
        "storage.put" -> {
            val encoded = JSONArray().put(p.get("value")).toString()
            val size = encoded.toByteArray().size
            require(size <= 262144) { "Запись превышает 256 КиБ" }
            db.beginTransaction()
            try {
                val used = db.rawQuery("SELECT coalesce(sum(length(CAST(value AS BLOB))+length(key)),0) FROM module_values WHERE module=? AND key<>?",args).use {
                    it.moveToFirst(); it.getLong(0)
                }
                require(used+size+key.length <= 10485760) { "Хранилище модуля заполнено" }
                db.execSQL("INSERT OR REPLACE INTO module_values VALUES(?,?,?)",arrayOf(module,key,encoded))
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        else -> error("Метод недоступен")
    }
    return true
}

internal fun moduleBackup(db: SQLiteDatabase): JSONArray = JSONArray().apply {
    db.rawQuery("SELECT module,key,value,author,schema FROM module_values JOIN modules ON module=id ORDER BY module,key",null).use {
        while(it.moveToNext()) put(JSONObject().put("module",it.getString(0)).put("key",it.getString(1))
            .put("value",JSONArray(it.getString(2)).get(0)).put("author",it.getString(3)).put("schema",it.getInt(4)))
    }
}
internal fun restoreModuleBackup(db: SQLiteDatabase, rows: JSONArray) {
    db.execSQL("DELETE FROM module_values")
    val schemas=mutableMapOf<String,Int>()
    for(i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        val id = row.getString("module")
        val schema=row.getInt("schema")
        require(moduleId.matches(id) && schema in 1..100 && schemas.getOrPut(id) { schema }==schema)
        val author = row.getString("author")
        db.execSQL("INSERT OR IGNORE INTO modules(id,author) VALUES(?,?)",arrayOf(id,author))
        require(db.rawQuery("SELECT author FROM modules WHERE id=?",arrayOf(id)).use { it.moveToFirst(); it.getString(0)==author })
        moduleCall(db,id,"storage.put",row)
    }
    for((id,old) in schemas) {
        val installed=db.rawQuery("SELECT manifest FROM modules WHERE id=?",arrayOf(id)).use { it.moveToFirst(); it.getString(0) }
        val manifest=installed?.let(::JSONObject)
        if(manifest!=null) migrateModule(db,id,old,manifest)
        db.execSQL("UPDATE modules SET schema=? WHERE id=?",arrayOf(manifest?.getInt("dataSchema") ?: old,id))
    }
}

/** Called inside the same SQLite transaction as the package pointer or backup restore. */
internal fun migrateModule(db: SQLiteDatabase, id:String, old:Int, manifest: JSONObject) {
    val target=manifest.getInt("dataSchema")
    require(old in 1..target) { "Данные требуют более новой версии модуля" }
    for(version in old+1..target) {
        val steps=manifest.getJSONObject("migrations").getJSONArray(version.toString())
        require(steps.length() <= 100)
        for(step in steps.objects()) {
            val from=step.getString("from")
            val to=step.getString("to")
            val key=Regex("[A-Za-z0-9._-]{1,120}")
            require(key.matches(from) && key.matches(to) && to.length<=from.length) { "Некорректная миграция ключа" }
            db.execSQL("UPDATE module_values SET key=? WHERE module=? AND key=?",arrayOf(to,id,from))
        }
    }
}
