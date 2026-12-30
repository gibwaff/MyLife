package app.mylife.shell

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal class Today(private val db:SQLiteDatabase, private val now:()->LocalDate={LocalDate.now()}) {
    private val sources=mapOf("example.tasks" to "urn:mylife:examples:tasks","example.habits" to "urn:mylife:examples:habits")

    private fun installed():Set<String> {
        val result=mutableSetOf<String>()
        db.rawQuery("SELECT id,author FROM modules WHERE manifest IS NOT NULL AND schema=1 AND id IN (?,?)",sources.keys.toTypedArray()).use { c ->
            while(c.moveToNext()) if(sources[c.getString(0)]==c.getString(1)) result.add(c.getString(0))
        }
        return result
    }

    private fun entry(module:String,key:String,record:JSONObject,day:LocalDate):JSONObject? {
        if(record.getString("id")!=key) return null
        val name=record.getString("name")
        if(name.isBlank() || name.length>160) return null
        val row=JSONObject().put("module",module).put("key",key).put("name",name)
        if(module=="example.tasks") {
            val due=record.getString("due")
            if(due.isEmpty() || LocalDate.parse(due)>day) return null
            return row.put("group",if(due==day.toString()) "today" else "late")
                .put("due",due).put("priority",record.optString("priority","Обычный")).put("done",record.getBoolean("done"))
        }
        if(LocalDate.parse(record.getString("start"))>day) return null
        val schedule=record.getJSONArray("days")
        if((0 until schedule.length()).none { schedule.getInt(it)==day.dayOfWeek.value%7 }) return null
        val marks=record.getJSONArray("marks")
        return row.put("group","habits").put("done",(0 until marks.length()).any { marks.getString(it)==day.toString() })
    }

    fun read(deliver:(JSONArray)->Unit):JSONObject {
        val day=now()
        val active=installed()
        val order=mapOf("Высокий" to 0,"Обычный" to 1,"Низкий" to 2)
        val rows=mutableListOf<JSONObject>()
        for(module in active) {
            db.rawQuery("SELECT key,value FROM module_values WHERE module=?",arrayOf(module)).use { c ->
                while(c.moveToNext()) {
                    val row=runCatching { entry(module,c.getString(0),JSONArray(c.getString(1)).getJSONObject(0),day) }.getOrNull() ?: continue
                    if(module=="example.habits" || !row.getBoolean("done")) rows.add(row)
                }
            }
        }
        rows.sortWith(compareBy({it.optString("due")},{order[it.optString("priority")] ?: 1},{it.getString("name").lowercase()},{it.getString("key")}))
        rows.chunked(50).forEach { deliver(JSONArray(it)) }
        val cards=JSONArray()
        val sql="""SELECT m.id,m.manifest,v.value FROM today_sources s
            JOIN modules m ON m.id=s.module AND m.author=s.owner
            JOIN module_values v ON v.module=m.id AND v.key='mylife.today'
            WHERE m.manifest IS NOT NULL ORDER BY m.id"""
        db.rawQuery(sql,null).use { cursor ->
            while(cursor.moveToNext()) {
                val card=runCatching {
                    val manifest=JSONObject(cursor.getString(1))
                    require(manifest.opt("todayCard")==1)
                    val value=JSONArray(cursor.getString(2)).getJSONObject(0)
                    require(value.opt("date")==day.toString())
                    val title=value.get("title") as String
                    val summary=value.get("summary") as String
                    require(title.isNotBlank() && title.length<=80 && summary.isNotBlank() && summary.length<=160)
                    JSONObject().put("module",cursor.getString(0)).put("source",manifest.getString("name"))
                        .put("title",title).put("summary",summary)
                }.getOrNull()
                if(card!=null) cards.put(card)
            }
        }
        return JSONObject().put("cards",cards).put("date",day.toString()).put("installed",JSONArray(active.toList()))
    }

    fun mark(module:String,key:String,date:String,desired:Boolean) {
        db.beginTransaction()
        try {
            val day=now()
            require(date==day.toString()) { "День изменился. Обновите сводку." }
            require(module in installed()) { "Модуль недоступен" }
            val params=JSONObject().put("key",key)
            val record=moduleCall(db,module,"storage.get",params) as? JSONObject ?: error("Запись удалена")
            val row=entry(module,key,record,day) ?: error("Расписание записи изменилось")
            if(row.getBoolean("done")!=desired) {
                if(module=="example.tasks") record.put("done",desired)
                else {
                    val marks=record.getJSONArray("marks")
                    if(desired) marks.put(date)
                    else for(i in marks.length()-1 downTo 0) if(marks.getString(i)==date) marks.remove(i)
                }
                moduleCall(db,module,"storage.put",params.put("value",record))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}