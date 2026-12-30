package app.mylife.shell

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

internal val moduleId = Regex("[a-z][a-z0-9-]{0,28}([.][a-z][a-z0-9-]{0,28}){1,2}")
internal fun hashBytes(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
internal fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

internal class ModuleRepository(val context: Context, val store: Workspace) {
    private val prefs = context.getSharedPreferences("module-catalog",Context.MODE_PRIVATE)
    private val github = GitHubChannel(prefs)
    private val root = File(context.filesDir,"module-packages").apply { mkdirs() }
    private companion object { val packageLock=Any(); val bundled=mapOf("example.habits" to "habits.mylife","example.tasks" to "tasks.mylife") }
    val repo get() = prefs.getString("repo",null)?.takeIf { it.isNotBlank() } ?: context.getString(R.string.community_repository)
    val lastRefresh get()=prefs.getLong("updated",0)
    fun isBundled(id:String)=id in bundled
    fun catalog(): JSONArray {
        val list = JSONArray(context.assets.open("catalog/index.json").bufferedReader().use { it.readText() })
        JSONArray(prefs.getString("index","[]")).objects().filterNot { it.getString("id") in bundled }.forEach { list.put(it) }
        return list
    }
    fun refresh(source: String) {
        require(GitHubChannel.validRepo(source)) { "Введите owner/repo" }
        val url = URI("https://github.com/$source/releases/latest/download/module-index.json")
        val data = github.readAsset(url) { JSONArray(it.limitedBytes(262144).toString(Charsets.UTF_8)) }
        acceptIndex(source,data)
    }
    internal fun acceptIndex(source:String,data:JSONArray): Unit = synchronized(packageLock) {
        require(data.length() <= 300)
        val installedOwners=mutableMapOf<String,String>()
        store.readableDatabase.rawQuery("SELECT id,author FROM modules",null).use { rows ->
            while(rows.moveToNext()) installedOwners[rows.getString(0)]=rows.getString(1)
        }
        val owners=JSONArray(prefs.getString("index","[]")).objects().associate { it.getString("id") to it.getString("sourceUrl") }
        val ids = bundled.keys.toMutableSet()
        data.objects().forEach {
            validate(it)
            require(ids.add(it.getString("id"))) { "Повторяющийся ID" }
            require(it.getLong("size") in 1..4194304) { "Некорректный размер пакета" }
            val repo = it.getString("sourceUrl")
            val id=it.getString("id")
            require(listOfNotNull(owners[id],installedOwners[id]).all { owner -> owner==repo }) { "ID закреплён за другим репозиторием" }
            require(repo.startsWith("https://github.com/") && GitHubChannel.validRepo(repo.removePrefix("https://github.com/")))
            require(it.getString("url").startsWith("$repo/releases/download/") &&
                it.getString("url").removePrefix("$repo/releases/download/").matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9._-]*/[a-zA-Z0-9_-][a-zA-Z0-9._-]*[.]mylife")))
            require(it.getString("sha256").matches(Regex("[a-f0-9]{64}")))
        }
        prefs.edit().putString("repo",source).putString("index",data.toString()).putLong("updated",System.currentTimeMillis()).apply()
    }
    private fun validate(m: JSONObject) {
        require(moduleId.matches(m.getString("id")) && m.getInt("apiVersion")==1 && m.getInt("dataSchema") in 1..100)
        require(m.getInt("versionCode") > 0 && m.getString("entry")=="index.html")
        for (field in listOf("name","author","license","version","sourceUrl")) require(m.getString(field).length in 1..160)
        require(m.getString("icon").endsWith(".png"))
        if(m.has("todayCard")) require(m.opt("todayCard")==1 && m.getJSONArray("permissions").optString(0)=="storage") { "Неподдерживаемая карточка Сегодня" }
        val permissions = m.getJSONArray("permissions")
        require(permissions.length()==0 || (permissions.length()==1 && permissions.getString(0)=="storage"))
    }
    fun installed(): JSONArray = JSONArray().apply {
        store.readableDatabase.rawQuery("SELECT manifest FROM modules WHERE manifest IS NOT NULL ORDER BY id",null).use {
            while(it.moveToNext()) put(JSONObject(it.getString(0)))
        }
    }
    fun directory(id: String): File {
        val hash = store.readableDatabase.rawQuery("SELECT hash FROM modules WHERE id=? AND hash IS NOT NULL",arrayOf(id)).use {
            require(it.moveToFirst()) { "Модуль удалён" }; it.getString(0)
        }
        return File(root,hash)
    }
    fun install(item: JSONObject) {
        val id = item.getString("id")
        val asset=bundled[id]
        val bytes = if(asset!=null) context.assets.open("catalog/$asset").use { it.limitedBytes(4194304) }
            else github.readAsset(URI(item.getString("url"))) { it.limitedBytes(4194304) }
        installVerified(item,bytes)
    }
    internal fun installVerified(item: JSONObject,bytes: ByteArray): Unit = synchronized(packageLock) {
        val id=item.getString("id")
        require(bytes.size<=4194304 && bytes.size.toLong()==item.getLong("size")) { "Размер пакета не совпал" }
        val hash = hashBytes(bytes)
        require(hash == item.getString("sha256")) { "Хеш пакета не совпал" }
        val staging = File(root,"stage-"+UUID.randomUUID())
        check(staging.mkdir())
        try {
            unpack(bytes, staging)
            val m = JSONObject(File(staging,"manifest.json").readText())
            validate(m)
            require(m.opt("todayCard")==item.opt("todayCard"))
            for(k in listOf("id","author","sourceUrl","license","name","versionCode","version","permissions","apiVersion","dataSchema","icon","entry"))
                require(m.get(k).toString()==item.get(k).toString()) { "Несовпадение поля $k" }
            val files = staging.listFiles()!!.filter { it.name!="manifest.json" }
            val hashes = m.getJSONObject("hashes")
            require(files.size == hashes.length() && files.any { it.name=="index.html" } && files.any { it.name==m.getString("icon") })
            require(files.any { it.name=="license.txt" })
            val icon=File(staging,m.getString("icon"))
            val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
            android.graphics.BitmapFactory.decodeFile(icon.path,bounds)
            val png=icon.inputStream().use { java.io.DataInputStream(it).readLong() == -8552249625308161526L }
            require(png && bounds.outWidth in 1..256 && bounds.outHeight in 1..256) { "Требуется иконка PNG до 256×256" }
            files.forEach { require(hashBytes(it.readBytes())==hashes.getString(it.name)) }
            val destination = File(root,hash)
            if(!destination.exists()) check(staging.renameTo(destination))
            val db = store.writableDatabase
            db.beginTransaction()
            try {
                db.rawQuery("SELECT author,manifest,schema FROM modules WHERE id=?",arrayOf(id)).use {
                    if(it.moveToFirst()) {
                        require(it.getString(0)==m.getString("sourceUrl")) { "ID закреплён за другим репозиторием" }
                        migrateModule(db,id,it.getInt(2),m)
                        if(!it.isNull(1)) require(JSONObject(it.getString(1)).getInt("versionCode") < m.getInt("versionCode")) { "Версия уже установлена" }
                    }
                }
                db.execSQL("INSERT OR REPLACE INTO modules(id,author,manifest,hash,schema) VALUES(?,?,?,?,?)",arrayOf(id,m.getString("sourceUrl"),m.put("size",bytes.size).toString(),hash,m.getInt("dataSchema")))
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        } finally { staging.deleteRecursively(); collectPackages() }
    }
    fun uninstall(id: String, erase: Boolean): Unit = synchronized(packageLock) {
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE modules SET manifest=NULL,hash=NULL WHERE id=?",arrayOf(id))
            if(erase) db.delete("today_sources","module=?",arrayOf(id))
            if(erase) db.delete("module_values","module=?",arrayOf(id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        collectPackages()
    }
    private fun collectPackages() {
        val active=mutableSetOf<String>()
        store.readableDatabase.rawQuery("SELECT hash FROM modules WHERE hash IS NOT NULL",null).use {
            while(it.moveToNext()) active.add(it.getString(0))
        }
        root.listFiles()?.filter { it.name !in active && it.name.matches(Regex("[a-f0-9]{64}|stage-[a-f0-9-]{36}")) }?.forEach { it.deleteRecursively() }
    }
    fun panelModules(): JSONArray = JSONArray().apply {
        for(m in installed().objects()) {
            val icon=File(directory(m.getString("id")),m.getString("icon"))
            val item=JSONObject().put("id",m.getString("id")).put("name",m.getString("name")).put("author",m.getString("author"))
            val bitmap=android.graphics.BitmapFactory.decodeFile(icon.path)
            if(bitmap!=null) {
                val thumb=android.graphics.Bitmap.createScaledBitmap(bitmap,32,32,true)
                val bytes=java.io.ByteArrayOutputStream()
                thumb.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes)
                item.put("image",android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP))
                if(thumb!==bitmap) thumb.recycle()
                bitmap.recycle()
            }
            put(item)
        }
    }
}

internal fun unpack(bytes: ByteArray, directory: File) {
    // v1 uses a flat ZIP with a standard central directory and no archive comment.
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val end = bytes.size-22
    require(end>=0 && buf.getInt(end)==0x06054b50)
    val count = buf.getShort(end+10).toInt()
    require(count in 2..64)
    var pos = buf.getInt(end+16)
    repeat(count) {
        require(pos in 0..end-46 && buf.getInt(pos)==0x02014b50)
        val mode = (buf.getInt(pos+38) ushr 28)
        require(mode==0 || mode==8) { "Допускаются только обычные файлы" }
        pos += 46 + (buf.getShort(pos+28).toInt() and 65535) + (buf.getShort(pos+30).toInt() and 65535) + (buf.getShort(pos+32).toInt() and 65535)
    }
    require(pos==end)
    var total=0
    var entries=0
    ZipInputStream(bytes.inputStream()).use { zip ->
        while(true) {
            val entry=zip.nextEntry ?: break
            require(++entries<=count && entry.name.matches(Regex("[a-z0-9][a-z0-9_-]{0,59}[.](html|js|css|json|wasm|png|svg|txt)")))
            val file=File(directory,entry.name)
            require(file.createNewFile()) { "Повторяющееся имя файла" }
            val data=zip.limitedBytes(minOf(2097152,8388608-total))
            total+=data.size
            file.writeBytes(data)
        }
    }
    require(entries==count)
}
