package app.mylife.shell

import android.net.Uri
import android.os.SystemClock
import android.webkit.*
import android.widget.FrameLayout
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class ModuleView(private val frame: FrameLayout, private val repository: ModuleRepository) {
    private var view: WebView? = null
    private var current = ""
    private var executor: ThreadPoolExecutor? = null

    fun close() {
        executor?.shutdownNow()
        executor = null
        view?.let { frame.removeView(it); it.destroy() }
        view = null
        current = ""
    }
    fun show(id: String, footerDp: Int) {
        if(id.isEmpty()) { close(); return }
        val layout = FrameLayout.LayoutParams(-1,-1).apply {
            bottomMargin = (footerDp.coerceIn(48,180)*frame.resources.displayMetrics.density).toInt()
        }
        if(current==id && view!=null) { view!!.layoutParams=layout; return }
        close()
        require(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) { "Обновите Android System WebView" }
        val dir=repository.directory(id)
        val manifest=JSONObject(File(dir,"manifest.json").readText())
        val allowed=manifest.getJSONArray("permissions").let { it.length()==1 && it.getString(0)=="storage" }
        val host="m-"+hashBytes(id.toByteArray()).take(32)+".invalid"
        val origin="https://$host"
        val web=WebView(frame.context)
        val queue=ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,ArrayBlockingQueue(24))
        executor=queue
        view=web
        current=id
        with(web.settings) {
            javaScriptEnabled=true
            allowFileAccess=false
            allowContentAccess=false
            blockNetworkLoads=true
            domStorageEnabled=false
            setGeolocationEnabled(false)
            cacheMode=WebSettings.LOAD_NO_CACHE
        }
        web.webChromeClient=object: WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
        }
        web.webViewClient=object: WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest)=true
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                val url=r.url
                val name=url.encodedPath?.removePrefix("/").orEmpty()
                if(url.scheme!="https" || url.encodedAuthority!=host || r.method!="GET" ||
                    !manifest.getJSONObject("hashes").has(name)) return WebResourceResponse("text/plain","utf-8",null)
                val mime=when(name.substringAfterLast('.')) {
                    "js" -> "application/javascript"; "html" -> "text/html"; "css" -> "text/css"
                    "png" -> "image/png"; "svg" -> "image/svg+xml"; "wasm" -> "application/wasm"; else -> "text/plain"
                }
                val headers=mapOf("Content-Security-Policy" to
                    "default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self'; img-src 'self'; worker-src blob:; connect-src 'self'; frame-src 'none'; form-action 'none'; base-uri 'none'; object-src 'none'",
                    "X-Content-Type-Options" to "nosniff","Cache-Control" to "no-store")
                return WebResourceResponse(mime,"utf-8",200,"OK",headers,File(dir,name).inputStream())
            }
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                close()
                Toast.makeText(frame.context,"Модуль остановлен. Откройте его снова.",Toast.LENGTH_LONG).show()
                return true
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) web.webViewRenderProcessClient = object: WebViewRenderProcessClient() {
            override fun onRenderProcessUnresponsive(v: WebView, renderer: WebViewRenderProcess?) {
                if(view===v) {
                    close()
                    Toast.makeText(frame.context,"Модуль не отвечает. Выберите другую вкладку.",Toast.LENGTH_LONG).show()
                }
            }
            override fun onRenderProcessResponsive(v: WebView, renderer: WebViewRenderProcess?) {}
        }
        var started=0L
        var requests=0
        WebViewCompat.addWebMessageListener(web,"ModuleHost",setOf(origin)) { _,message,source,main,reply ->
            if(!main || source != Uri.parse(origin) || view!==web) return@addWebMessageListener
            val now=SystemClock.elapsedRealtime()
            if(now-started>=1000) { started=now; requests=0 }
            if(message.type != androidx.webkit.WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val raw=message.data.orEmpty()
            if(++requests>100 || raw.length>300000 || queue.queue.remainingCapacity()==0) {
                close()
                Toast.makeText(frame.context,"Превышен лимит запросов модуля",Toast.LENGTH_LONG).show()
                return@addWebMessageListener
            }
            queue.execute {
                val response=JSONObject()
                try {
                    val req=JSONObject(raw)
                    response.put("requestId",req.getLong("requestId"))
                    require(allowed) { "Доступ к хранилищу не выдан" }
                    response.put("result",moduleCall(repository.store.writableDatabase,id,req.getString("method"),req.getJSONObject("params")))
                } catch(e: Exception) { response.put("error",JSONObject().put("code","REQUEST_REJECTED").put("message",e.localizedMessage ?: "Ошибка запроса")) }
                frame.post { if(view===web) reply.postMessage(response.toString()) }
            }
        }
        frame.addView(web,layout)
        web.loadUrl("$origin/index.html")
    }
}
