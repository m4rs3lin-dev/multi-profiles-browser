package app.profilebrowser.slot

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.profilebrowser.R
import app.profilebrowser.data.AppJson
import app.profilebrowser.data.LaunchConfig
import app.profilebrowser.ui.AppTheme
import java.util.Locale

/**
 * Активность браузера одного профиля. Конкретные подклассы (BrowserSlot0..9Activity) объявлены в манифесте,
 * каждый со своим android:process — отсюда полная изоляция данных и собственный прокси на профиль.
 */
open class BrowserActivity : ComponentActivity() {
    private var vm: BrowserViewModel? = null
    private var chooserCb: ValueCallback<Array<Uri>>? = null
    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        chooserCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)); chooserCb = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SlotRuntime.activity = this
        val cfg = fetchConfig(intent) ?: run { Toast.makeText(this, R.string.slot_no_config, Toast.LENGTH_LONG).show(); dieSoon(); return }

        // ВАЖНО: суффикс каталога данных задаётся до любого обращения к WebView/androidx.webkit в этом процессе.
        val suffix = cfg.profile.dataSuffix()
        val bound = SlotRuntime.boundSuffix
        if (bound != null && bound != suffix) {
            // Процесс уже обслуживал другой профиль/поколение — смешивать данные нельзя. Перезапустимся чистым процессом.
            Toast.makeText(this, R.string.slot_dirty, Toast.LENGTH_LONG).show(); dieSoon(); return
        }
        if (bound == null) {
            try { WebView.setDataDirectorySuffix(suffix) } catch (e: IllegalStateException) { Toast.makeText(this, R.string.slot_dirty, Toast.LENGTH_LONG).show(); dieSoon(); return }
            SlotRuntime.boundSuffix = suffix
        }
        // Accept-Language / navigator.language на уровне движка берутся из локали процесса.
        runCatching { Locale.setDefault(Locale.forLanguageTag(cfg.effectiveLanguages.first())) }

        SlotStartup.task = intent.getStringExtra(SlotControl.EXTRA_TASK)
        val v = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = BrowserViewModel(application, cfg) as T
        })[BrowserViewModel::class.java]
        vm = v
        v.attach(this)
        v.fileChooser = { cb, p -> chooserCb?.onReceiveValue(null); chooserCb = cb; chooser.launch(p.createIntent()); true }
        v.importPendingCookies()

        if (SlotStartup.task == SlotControl.TASK_EXPORT_COOKIES) {
            SlotStartup.task = null
            v.exportCookiesToMain()
            finishAndRemoveTask(); Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 500)
            return
        }
        setContent { AppTheme(cfg.settings.theme) { BrowserRoot(v, onClose = ::closeProfile) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val v = vm ?: return
        when (intent.getStringExtra(SlotControl.EXTRA_TASK)) {
            SlotControl.TASK_LEAK -> { v.screen = Screen.LEAK; v.leak.run() }
            SlotControl.TASK_EXPORT_COOKIES -> v.exportCookiesToMain()
        }
    }

    private fun fetchConfig(i: Intent): LaunchConfig? {
        val id = i.getStringExtra(SlotControl.EXTRA_PROFILE) ?: return null
        val b = runCatching { contentResolver.call(Uri.parse("content://$packageName.config"), "launch_config", id, null) }.getOrNull()
        return b?.getString("json")?.let { runCatching { AppJson.decodeFromString(LaunchConfig.serializer(), it) }.getOrNull() }
    }

    private fun dieSoon() {
        finishAndRemoveTask()
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 1200)
    }

    fun closeProfile() {
        finishAndRemoveTask()
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 400)
    }

    override fun onPause() { super.onPause(); vm?.tabs?.forEach { it.webView.onPause() } }
    override fun onResume() { super.onResume(); vm?.currentTab()?.webView?.onResume() }

    override fun onDestroy() {
        vm?.detach()
        if (SlotRuntime.activity === this) SlotRuntime.activity = null
        super.onDestroy()
    }
}
