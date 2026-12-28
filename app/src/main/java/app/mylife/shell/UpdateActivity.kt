package app.mylife.shell

import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future

class UpdateActivity : Activity() {
    private val feed by lazy { ReleaseFeed(this) }
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private var running: Future<*>? = null
    private var pending: File? = null
    private val padding get() = (20 * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Обновления MyLife"
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.canvas) }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(padding, padding, padding, padding) }
        scroll.addView(body)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                android.view.WindowInsets.CONSUMED
            }
        }
        setContentView(scroll)
        feed.directory.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000 }?.forEach { it.delete() }
        if (feed.address.isBlank()) settings() else checkLatest()
    }

    private fun page(text: String) {
        body.removeAllViews()
        body.addView(heading("Обновления MyLife",30))
        body.addView(TextView(this).apply { setTextColor(Palette.rose); textSize=15f; setText("Установлена версия "+feed.installed.versionName) },block(4))
        status = TextView(this).apply {
            textSize=18f; setTextColor(Palette.ink); setText(text)
            background=surface(android.graphics.Color.WHITE,22,true)
            setPadding(padding,padding,padding,padding)
            accessibilityLiveRegion=android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.addView(status,block(22))
    }
    private fun button(label: String, primary: Boolean=false, click: () -> Unit) {
        body.addView(Button(this).apply { text = label; roundAction(primary); setOnClickListener { click() } },block())
    }
    private fun settings() {
        page("Репозиторий GitHub или HTTPS-манифест")
        val field = EditText(this).apply { setSingleLine(); hint = "owner/repo"; setText(feed.address); roundField() }
        body.addView(field,block())
        button("Сохранить и проверить",primary=true) {
            val source = field.text.toString()
            page("Проверяем источник…")
            background({ feed.setAddress(source) }) {
                UpdateWorker.schedule(this)
                if (Build.VERSION.SDK_INT >= 33 && !getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 8)
                checkLatest()
            }
        }
        button("Закрыть") { finish() }
    }

    private fun <T> background(task: () -> T, done: (T) -> Unit) {
        running = executor.submit {
            try {
                val result = task()
                runOnUiThread { if (!isDestroyed && !isFinishing) done(result) }
            } catch (e: Exception) {
                runOnUiThread { if (!isDestroyed && !isFinishing) {
                    page("Не удалось завершить операцию. ${e.localizedMessage.orEmpty()}")
                    button("Повторить проверку",primary=true) { checkLatest() }
                    button("Изменить источник") { settings() }
                } }
            }
        }
    }

    private fun checkLatest() {
        if (feed.address.isBlank()) { settings(); return }
        page("Проверяем обновления…")
        background({ feed.latest() }) { release ->
            if (release == null) page("Установлена актуальная версия ${feed.installed.versionName}")
            else {
                page("Доступна MyLife ${release.name}\n\n${release.changes}")
                button("Обновить",primary=true) { startDownload(release) }
                button("Позже") {
                    feed.prefs.edit().putInt("later", release.code).putLong("until", System.currentTimeMillis() + 86400000)
                        .remove("notified").apply()
                    getSystemService(NotificationManager::class.java).cancel(10)
                    finish()
                }
            }
            body.addView(TextView(this).apply { setTextColor(Palette.ink); text = "Источник · ${feed.address}" },block(16))
            if (Build.VERSION.SDK_INT >= 33 && !getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                button("Включить уведомления") { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 8) }
            button("Изменить источник") { settings() }
            button("Закрыть") { finish() }
        }
    }
    private fun startDownload(selected: Release) {
        page("Подготовка загрузки…")
        button("Отменить") { running?.cancel(true); finish() }
        background({
            require(feed.latest() == selected) { "Выпуск изменился. Проверьте обновления снова" }
            feed.download(selected) { p -> runOnUiThread { status.text = "Загрузка APK · $p%" } }
        }) { file ->
            pending = file
            page("Обновление проверено")
            button("Установить",primary=true) { install(file) }
            install(file)
        }
    }
    private fun install(file: File) {
        try {
            if (!packageManager.canRequestPackageInstalls()) {
                startActivityForResult(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")), 9)
                return
            }
            val uri = FileProvider.getUriForFile(this, "$packageName.updates", file)
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) { status.text = "Установка недоступна. ${e.localizedMessage}" }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 9) {
            if (packageManager.canRequestPackageInstalls()) pending?.let { install(it) }
            else status.text = "Установка из MyLife не разрешена. Вы можете вернуться к обновлению позже."
        }
    }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
}
