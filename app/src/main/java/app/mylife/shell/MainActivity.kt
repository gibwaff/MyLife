package app.mylife.shell

import android.app.AlertDialog
import android.content.Intent
import android.widget.Toast
import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.webkit.*
import androidx.webkit.WebViewAssetLoader

class MainActivity : Activity() {
    private lateinit var browser: WebView

    private val store by lazy { Workspace(this) }

    private val repository by lazy { ModuleRepository(this, store) }
    private lateinit var moduleView: ModuleView
    private var pendingModule = ""
    private var pendingPin = ""

    private val todayWorker=java.util.concurrent.Executors.newSingleThreadExecutor()
    private val today by lazy { Today(store.writableDatabase) }
    private fun todayReply(request:Int,event:String,data:Any) {
        val message=org.json.JSONObject().put("request",request).put("event",event).put("data",data)
        val script="window.todayReply?.(JSON.parse("+org.json.JSONObject.quote(message.toString())+"))"
        runOnUiThread { if(!isDestroyed && !isFinishing) browser.evaluateJavascript(script,null) }
    }
    inner class Bridge {
        @JavascriptInterface fun readToday(request:Int) {
            todayWorker.execute {
                runCatching { today.read { todayReply(request,"rows",it) } }
                    .onSuccess { todayReply(request,"ready",it) }
                    .onFailure { todayReply(request,"error","Не удалось загрузить сводку") }
            }
        }
        @JavascriptInterface fun markToday(request:Int,module:String,key:String,day:String,desired:Boolean) {
            todayWorker.execute {
                runCatching { today.mark(module,key,day,desired) }
                    .onSuccess { todayReply(request,"saved",true) }
                    .onFailure { todayReply(request,"error",it.localizedMessage ?: "Не удалось сохранить отметку") }
            }
        }
        @JavascriptInterface fun installedModules() = repository.panelModules().toString()
        @JavascriptInterface fun takeModule(): String = pendingModule.also { pendingModule="" }
        @JavascriptInterface fun takePin(): String = pendingPin.also { pendingPin = "" }
        @JavascriptInterface fun displayModule(id: String, footer: Int) = runOnUiThread {
            runCatching { moduleView.show(id, footer) }.onFailure {
                moduleView.close()
                this@MainActivity.notice(it.localizedMessage)
            }
        }
        @JavascriptInterface fun panel(): String = store.panel().orEmpty()
        @JavascriptInterface fun save(raw: String, action: String, module: String): Boolean =
            runCatching { store.savePanel(raw, action, module) }.isSuccess
        @JavascriptInterface fun open(tool: String) {
            runOnUiThread {
                when (tool) {
                    "catalog" -> startActivityForResult(Intent(this@MainActivity, ModuleCatalogActivity::class.java), 30)
                    "updates" -> startActivity(Intent(this@MainActivity, UpdateActivity::class.java))
                    "history" -> AlertDialog.Builder(this@MainActivity).setTitle("Журнал изменений панели")
                        .setMessage(store.recent()).setPositiveButton("Закрыть", null).showStyled()
                    "export" -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE,"MyLife-backup.json"), 20)
                    "import" -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"),21)
                }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode == 30) {
            pendingModule = data?.getStringExtra("openModule").orEmpty()
            pendingPin = data?.getStringExtra("pin").orEmpty()
            browser.reload()
            return
        }
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK || requestCode !in 20..21) return
        Thread {
            val result = runCatching {
                if (requestCode == 20) {
                    val bytes = store.archive().toByteArray()
                    require(bytes.size <= 32 * 1024 * 1024) { "Копия превышает 32 МБ" }
                    requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                } else {
                    val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { it.limitedBytes(32 * 1024 * 1024) }
                    val raw=bytes.toString(Charsets.UTF_8)
                    val payload=store.archivePayload(raw)
                    val name=contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                        if(it.moveToFirst()) it.getString(0) else null
                    } ?: "Копия MyLife"
                    val date=payload.optLong("exportedAt").takeIf { it>0 }?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) }
                    val count=payload.getJSONArray("records").length()+(payload.optJSONArray("moduleValues")?.length() ?: 0)
                    val format=org.json.JSONObject(raw).getInt("format")
                    val info=listOfNotNull(name,date,"Формат $format · ${bytes.size} байт · Записей $count","Текущие данные будут заменены.").joinToString("\n")
                    runOnUiThread {
                        if(!isFinishing && !isDestroyed) AlertDialog.Builder(this).setTitle("Восстановить копию?").setMessage(info)
                            .setNegativeButton("Отмена",null).setPositiveButton("Восстановить") { _,_ ->
                                Thread {
                                    val restored=runCatching { store.importArchive(raw) }
                                    runOnUiThread { if(!isDestroyed) {
                                        if(restored.isSuccess) browser.reload()
                                        notice(restored.exceptionOrNull()?.localizedMessage ?: "Данные восстановлены")
                                    } }
                                }.start()
                            }.showStyled()
                    }
                }
            }
            runOnUiThread {
                if (!isDestroyed) {
                    if (requestCode==20 || result.isFailure) notice(result.exceptionOrNull()?.localizedMessage ?: "Готово")
                }
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(242, 243, 245)
        window.navigationBarColor = Color.WHITE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        browser = WebView(this)
        val frame = android.widget.FrameLayout(this)
        frame.addView(browser)
        moduleView = ModuleView(frame, repository)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            frame.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsets.CONSUMED
            }
        }
        setContentView(frame)
        val assets = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        with(browser.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        browser.webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                moduleView.close()
                store.panel()?.let { raw ->
                    val panel=org.json.JSONObject(raw).put("active","library")
                    store.savePanel(panel.toString(),"","")
                }
                recreate()
                return true
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                assets.shouldInterceptRequest(request.url) ?: WebResourceResponse("text/plain", "utf-8", null)
        }
        browser.addJavascriptInterface(Bridge(), "MyLife")
        UpdateWorker.onOpen(this)
        browser.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    override fun onResume() { super.onResume(); browser.evaluateJavascript("window.refreshToday?.()",null) }

    override fun onDestroy() { todayWorker.shutdownNow(); moduleView.close(); browser.destroy(); super.onDestroy() }

    @Deprecated("Compatibility with Android system back")
    override fun onBackPressed() {
        browser.evaluateJavascript("window.goBack && window.goBack()") { handled ->
            if (handled != "true") finish()
        }
    }
}
