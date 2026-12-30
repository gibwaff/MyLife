package app.mylife.shell

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE)
class TodayTest {
    @Test fun cardsFollowConsentOwnerAndLocalDate() {
        val store=Workspace(RuntimeEnvironment.getApplication())
        try {
            val db=store.writableDatabase
            val date=LocalDate.parse("2026-12-30")
            val today=Today(db){date}
            fun cards()=today.read {}.getJSONArray("cards")
            for(id in listOf("test.one","test.two")) {
                db.execSQL("INSERT INTO modules(id,author,manifest) VALUES(?,?,?)",arrayOf(id,id,"""{"todayCard":1,"dataSchema":1,"name":"Reading"}"""))
                moduleCall(db,id,"storage.put",JSONObject().put("key","mylife.today").put("value",
                    JSONObject().put("date",date.toString()).put("title",id).put("summary","12 / 20")))
            }
            assertEquals(0,cards().length())
            db.execSQL("INSERT INTO today_sources VALUES('test.one','test.one'),('test.two','wrong')")
            assertEquals("test.one",cards().getJSONObject(0).getString("title"))
            assertEquals(1,cards().length())
            assertEquals(0,Today(db){date.plusDays(1)}.read {}.getJSONArray("cards").length())
            store.savePanel("""{"panel":["overview"],"active":"overview"}""","","")
            val backup=store.archive()
            db.delete("today_sources",null,null)
            store.importArchive(backup)
            assertEquals(1,cards().length())
            val value=JSONObject().put("date",date.toString()).put("title","x".repeat(81)).put("summary","12 / 20")
            moduleCall(db,"test.one","storage.put",JSONObject().put("key","mylife.today").put("value",value))
            assertEquals(0,cards().length())
        } finally {store.close()}
    }

    @Test fun largeDayIsDeliveredInBoundedPages() {
        val store=Workspace(RuntimeEnvironment.getApplication())
        try {
            val db=store.writableDatabase
            db.execSQL("INSERT INTO modules(id,author,manifest,schema) VALUES('example.tasks','urn:mylife:examples:tasks','{}',1)")
            db.beginTransaction()
            try {
                for(i in 0 until 1000) {
                    val record=JSONObject().put("id","t$i").put("name","Задача $i").put("due","2026-12-30").put("done",false)
                    db.execSQL("INSERT INTO module_values VALUES('example.tasks',?,?)",arrayOf("t$i",JSONArray().put(record).toString()))
                }
                db.setTransactionSuccessful()
            } finally {db.endTransaction()}
            val pages=mutableListOf<Int>()
            val start=System.nanoTime()
            Today(db){LocalDate.parse("2026-12-30")}.read {pages.add(it.length())}
            println("1000 rows read and sorted in "+(System.nanoTime()-start)/1000000+" ms (Robolectric)")
            assertEquals(List(20){50},pages)
        } finally {store.close()}
    }

    @Test fun scheduleOrderingAndTransactionalMarks() {
        val store=Workspace(RuntimeEnvironment.getApplication())
        try {
            val db=store.writableDatabase
            val tasks="example.tasks"
            val habits="example.habits"
            for(name in listOf("tasks","habits")) db.execSQL("INSERT INTO modules(id,author,manifest,schema) VALUES(?,?,?,1)", arrayOf("example.$name","urn:mylife:examples:$name","{}"))
            fun put(module:String,key:String,raw:String) {
                val value=JSONObject(raw).put("id",key).put("name",key)
                moduleCall(db,module,"storage.put",JSONObject().put("key",key).put("value",value))
            }
            fun get(module:String,key:String)=moduleCall(db,module,"storage.get",JSONObject().put("key",key)) as JSONObject
            var date=LocalDate.parse("2026-12-30")
            val summary=Today(db){date}
            fun read():List<JSONObject> {
                val rows=mutableListOf<JSONObject>()
                summary.read {rows.addAll(it.objects())}
                return rows
            }
            put(tasks,"high","""{"due":"2026-12-30","priority":"Высокий","done":false,"steps":[1]}""")
            put(tasks,"low","""{"due":"2026-12-30","priority":"Низкий","done":false}""")
            put(tasks,"older","""{"due":"2026-12-29","done":false}""")
            put(tasks,"future","""{"due":"2026-12-31","done":false}""")
            put(tasks,"invalid","""{"due":"invalid","done":false}""")
            put(habits,"walk","""{"start":"2026-12-30","days":[3],"marks":[]}""")
            assertEquals(listOf("older","high","low"),read().filter {it.getString("module")==tasks}.map {it.getString("key")})
            repeat(2){summary.mark(tasks,"high",date.toString(),true);summary.mark(habits,"walk",date.toString(),true)}
            assertEquals("[1]",get(tasks,"high").getJSONArray("steps").toString())
            assertEquals(1,get(habits,"walk").getJSONArray("marks").length())
            assertFalse(read().any {it.getString("key")=="high"})
            summary.mark(tasks,"high",date.toString(),false)
            summary.mark(habits,"walk",date.toString(),false)
            assertFalse(get(tasks,"high").getBoolean("done"))
            assertEquals(0,get(habits,"walk").getJSONArray("marks").length())
            date=date.plusDays(1)
            assertTrue(runCatching {summary.mark(habits,"walk","2026-12-30",true)}.isFailure)
            assertFalse(read().any {it.getString("key")=="walk"})
            db.execSQL("UPDATE modules SET manifest=NULL WHERE id=?",arrayOf(tasks))
            assertTrue(read().isEmpty())
            assertTrue(runCatching {summary.mark(tasks,"high",date.toString(),true)}.isFailure)
        } finally {store.close()}
    }
}