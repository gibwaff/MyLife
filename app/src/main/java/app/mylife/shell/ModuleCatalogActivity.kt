package app.mylife.shell

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import org.json.JSONObject

class ModuleCatalogActivity : Activity() {
    private val repository by lazy { ModuleRepository(this,Workspace(this)) }
    private lateinit var updated:TextView
    private lateinit var cards: LinearLayout
    private lateinit var status: TextView
    private lateinit var search: EditText
    private lateinit var controls: LinearLayout
    private var installedOnly = false
    private var busy = false
    private var retrySource:String?=null
    private lateinit var refreshButton:Button
    private lateinit var root:LinearLayout
    private lateinit var scroll:ScrollView
    private var selected:String?=null
    private var listPosition=0
    private fun dp(value: Int) = (value*resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun label(value: String, size: Int) = TextView(this).apply { text = value; textSize = size.toFloat(); setTextColor(Color.rgb(48,42,45)) }
    private fun button(value: String, primary: Boolean=false, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        roundAction(primary)
        setOnClickListener { if (!busy) action() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scroll=ScrollView(this).apply { fitsSystemWindows=true; setBackgroundColor(Palette.canvas) }
        root = column().apply {

            setPadding(dp(16),dp(12),dp(16),dp(8))
            setBackgroundColor(Color.rgb(244,243,245))
        }
        scroll.addView(root)
        setContentView(scroll)
        val header = LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
        header.addView(heading("Каталог модулей",28),LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("Готово") { finish() })
        root.addView(header)
        search = EditText(this).apply { hint="Поиск по названию или автору"; setSingleLine(); roundField() }
        root.addView(search,block(16))
        controls = LinearLayout(this)
        root.addView(controls,block())
        controls.addView(button("Доступные") { installedOnly=false; render() },LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(3) })
        controls.addView(button("Установленные") { installedOnly=true; render() },LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(3) })
        refreshButton=button("Обновить каталог",true) { refresh(retrySource ?: repository.repo) }
        root.addView(refreshButton,block())
        updated=label("",14)
        root.addView(updated,block())
        root.addView(button("Источник GitHub") { sourceDialog() },block())
        status=label("",14)
        status.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        root.addView(status,block())
        cards=column()
        root.addView(cards)
        search.addTextChangedListener(object: TextWatcher {
            override fun afterTextChanged(s: Editable?) { if (!busy) render() }
            override fun beforeTextChanged(s: CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s: CharSequence?,start:Int,before:Int,count:Int) {}
        })
        root.isFocusableInTouchMode=true
        root.requestFocus()
        render()
    }
    private fun sourceDialog() {
        val input=EditText(this).apply { hint="owner/repo"; setSingleLine(); setText(retrySource ?: repository.repo); roundField() }
        AlertDialog.Builder(this).setTitle("Репозиторий каталога").setView(input)
            .setMessage("Укажите репозиторий сопровождающего, которому доверяете проверку пакетов.")
            .setNegativeButton("Отмена",null).setPositiveButton("Обновить") { _,_ ->
                val source=input.text.toString().trim()
                refresh(source)
            }.showStyled()
    }
    private fun refresh(source:String) {
        retrySource=source
        work("Загрузка индекса…", { repository.refresh(source) }, onError={ error ->
            refreshButton.text="Повторить обновление"
            val available=if(repository.lastRefresh==0L) "Доступны комплектные и установленные модули." else "Доступен сохранённый каталог."
            val reason=when(error) {
                is java.net.UnknownHostException, is java.net.ConnectException -> "Проверьте подключение к интернету."
                is java.net.SocketTimeoutException -> "Сервер не ответил вовремя."
                else -> error.localizedMessage.orEmpty()
            }
            status.text="Не удалось обновить $source. $reason $available"
        }) {
            retrySource=null
            refreshButton.text="Обновить каталог"
            status.text="Каталог обновлён"
        }
    }
    private fun render() {
        updated.text=if(repository.lastRefresh==0L) "Обновите каталог, чтобы увидеть модули сообщества" else
            "Последнее обновление · "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(repository.lastRefresh))
        cards.removeAllViews()
        for(i in 0..1) (controls.getChildAt(i) as Button).apply { isSelected=(i==1)==installedOnly; roundAction(isSelected) }
        val installed=repository.installed().objects().associateBy { it.getString("id") }
        val catalog=repository.catalog().objects().associateBy { it.getString("id") }
        val query=search.text.toString().trim()
        val rows=(if(installedOnly) installed else catalog).values.filter {
            it.getString("name").contains(query,true) || it.getString("author").contains(query,true)
        }
        status.text=if(rows.isEmpty()) "Модули не найдены" else ""
        for(item in rows) {
            val id=item.getString("id")
            val local=installed[id]
            val card=column().apply { setPadding(dp(18),dp(18),dp(18),dp(18)); background=surface(Color.WHITE,22,true) }
            cards.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
            val title=LinearLayout(this).apply { gravity=android.view.Gravity.CENTER_VERTICAL }
            val image=ImageView(this).apply { setImageResource(R.drawable.mark) }
            if(local!=null) {
                val file=java.io.File(repository.directory(id),local.getString("icon"))
                android.graphics.BitmapFactory.decodeFile(file.path)?.let(image::setImageBitmap)
            } else if(id=="example.habits") image.setImageResource(R.drawable.habits)
            else if(id=="example.tasks") image.setImageResource(R.drawable.tasks)
            title.addView(image,LinearLayout.LayoutParams(dp(42),dp(42)).apply { marginEnd=dp(12) })
            title.addView(heading(item.getString("name"),22))
            card.addView(title)
            card.addView(label(if(repository.isBundled(id)) "В комплекте MyLife" else "Из GitHub",14),block())
            card.addView(label(description(item),16),block())
            val latest=catalog[id]
            if(local!=null && latest!=null && latest.getInt("versionCode")>local.getInt("versionCode"))
                card.addView(button("Обновить до "+latest.getString("version"),true) { confirmInstall(latest) },block())
            card.addView(label(listOf("author","version","license").joinToString(" · ") { item.getString(it) },14),block(4))
            card.addView(button("Подробнее") {
                listPosition=scroll.scrollY
                selected=id
                render()
                scroll.scrollTo(0,0)
            },block())
        }
        val id=selected ?: return
        val local=installed[id]
        val latest=catalog[id]
        val item=local ?: latest
        if(item==null) { backToList();return }
        for(i in 0 until root.childCount) root.getChildAt(i).visibility=if(root.getChildAt(i)==cards || root.getChildAt(i)==status) View.VISIBLE else View.GONE
        cards.removeAllViews()
        cards.addView(button("‹  К каталогу") { backToList() })
        cards.addView(heading(item.getString("name"),28),block(18))
        cards.addView(label(description(item),16),block())
        cards.addView(label(details(item),16).apply {
            background=surface(Color.WHITE,18,true);setPadding(dp(16),dp(16),dp(16),dp(16))
        },block())
        if(latest!=null && (local==null || latest.getInt("versionCode")>local.getInt("versionCode")))
            cards.addView(button(if(local==null) "Установить" else "Обновить до "+latest.getString("version"),true) {confirmInstall(latest)},block())
        if(local!=null) {
            if(local.opt("todayCard")==1) {
                val db=repository.store.writableDatabase
                val args=arrayOf(id,local.getString("sourceUrl"))
                val enabled=db.rawQuery("SELECT 1 FROM today_sources WHERE module=? AND owner=?",args).use { it.moveToFirst() }
                cards.addView(android.widget.Switch(this).apply {
                    text="Показывать в Сегодня"
                    minHeight=dp(48)
                    isChecked=enabled
                    setOnCheckedChangeListener { _,checked ->
                        if(checked) db.execSQL("INSERT OR IGNORE INTO today_sources VALUES(?,?)",args)
                        else db.delete("today_sources","module=? AND owner=?",args)
                    }
                },block())
                cards.addView(button("Открыть модуль") {
                    setResult(RESULT_OK,Intent().putExtra("openModule",id))
                    finish()
                },block())
            }
            val panel=JSONObject(repository.store.panel() ?: "{}").optJSONArray("panel")
            val ids=panel?.let { (0 until it.length()).map(it::getString) }.orEmpty()
            if(id !in ids) cards.addView(button(if(ids.size<6) "На панель" else "Настроить заполненную панель") {
                if(ids.size<6) setResult(RESULT_OK,Intent().putExtra("pin",id))
                finish()
            },block())
            cards.addView(button("Удалить модуль") { confirmRemove(id) },block())
        }
    }
    private fun description(item:JSONObject)=item.optString("description").ifBlank {
        when(item.getString("id")) {
            "example.habits" -> "Расписание привычек и отметки по дням недели"
            else -> "Модуль для личного пространства MyLife"
        }
    }
    private fun backToList() {
        selected=null
        for(i in 0 until root.childCount) root.getChildAt(i).visibility=View.VISIBLE
        render()
        scroll.post { scroll.scrollTo(0,listPosition) }
    }
    override fun onBackPressed() {
        if(selected!=null) backToList() else super.onBackPressed()
    }
    private fun details(m: JSONObject): String {
        val access=if(m.getJSONArray("permissions").length()==0) "Без разрешений" else "Доступ к собственному хранилищу"
        val size=(m.optLong("size")+1023)/1024
        return m.getString("author")+" · "+m.getString("version")+" · "+m.getString("license")+"\n"+access+" · "+size+" КиБ\n"+(if(m.getString("sourceUrl").startsWith("urn:mylife:")) "В комплекте MyLife" else m.getString("sourceUrl"))
    }
    private fun confirmInstall(item: JSONObject) {
        AlertDialog.Builder(this).setTitle(item.getString("name")).setMessage(details(item))
            .setNegativeButton("Отмена",null).setPositiveButton("Подтвердить") { _,_ ->
                work("Установка пакета…",{ repository.install(item) }) {
                    val id=item.getString("id")
                    val panel=JSONObject(repository.store.panel() ?: "{}").optJSONArray("panel")
                    val ids=panel?.let { (0 until it.length()).map(it::getString) }.orEmpty()
                    status.text="Модуль установлен"
                    if(id !in ids && ids.size<6) AlertDialog.Builder(this).setMessage("Добавить модуль на нижнюю панель?")
                        .setNegativeButton("Позже",null).setPositiveButton("Добавить") { _,_ ->
                            setResult(RESULT_OK,Intent().putExtra("pin",id)); finish()
                        }.showStyled()
                }
            }.showStyled()
    }
    private fun confirmRemove(id: String) {
        val erase=CheckBox(this).apply { text="Также удалить записи модуля" }
        AlertDialog.Builder(this).setTitle("Удалить модуль?").setView(erase)
            .setNegativeButton("Отмена",null).setPositiveButton("Удалить") { _,_ ->
                val removeData=erase.isChecked
                work("Удаление…",{ repository.uninstall(id,removeData) }) { status.text="Модуль удалён" }
            }.showStyled()
    }
    private fun work(message: String, operation: () -> Unit, onError:(Throwable)->Unit={status.text=it.localizedMessage ?: "Операция не выполнена"}, done: () -> Unit) {
        if(busy) return
        busy=true
        status.text=message
        Thread {
            val result=runCatching(operation)
            runOnUiThread {
                if(isDestroyed || isFinishing) return@runOnUiThread
                busy=false
                render()
                result.onSuccess { done() }.onFailure(onError)
            }
        }.start()
    }
}