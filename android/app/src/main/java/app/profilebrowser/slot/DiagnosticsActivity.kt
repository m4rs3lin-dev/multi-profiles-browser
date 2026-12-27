package app.profilebrowser.slot

import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.webkit.WebViewFeature
import app.profilebrowser.R
import app.profilebrowser.fp.EngineInfo
import app.profilebrowser.fp.Level
import app.profilebrowser.ui.AppTheme

/** Работает в процессе :diag с собственным каталогом данных — главный процесс WebView не загружает. */
class DiagnosticsActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        runCatching { WebView.setDataDirectorySuffix("diag") }
        val feats = listOf(
            "MULTI_PROFILE" to WebViewFeature.MULTI_PROFILE,
            "PROXY_OVERRIDE" to WebViewFeature.PROXY_OVERRIDE,
            "PROXY_OVERRIDE_REVERSE_BYPASS" to WebViewFeature.PROXY_OVERRIDE_REVERSE_BYPASS,
            "DOCUMENT_START_SCRIPT" to WebViewFeature.DOCUMENT_START_SCRIPT,
            "WEB_MESSAGE_LISTENER" to WebViewFeature.WEB_MESSAGE_LISTENER,
            "REQUESTED_WITH_HEADER_ALLOW_LIST" to WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST,
            "MULTI_PROCESS" to WebViewFeature.MULTI_PROCESS,
        ).map { (n, f) -> n to WebViewFeature.isFeatureSupported(f) }
        val head = listOf(
            "WebView" to (EngineInfo.packageName(this) + " " + EngineInfo.version(this)),
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "setDataDirectorySuffix" to "OK (процесс :diag)",
        )
        setContent {
            AppTheme("system") {
                Scaffold(topBar = {
                    TopAppBar(title = { Text(stringResource(R.string.diag_title)) },
                        navigationIcon = { IconButton(onClick = { finish() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } })
                }) { pad ->
                    LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(head) { (k, v) -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { Text(k, style = MaterialTheme.typography.titleSmall); Text(v) } } }
                        items(feats) { (n, ok) ->
                            Card(Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(12.dp)) {
                                    app.profilebrowser.slot.LevelIcon(if (ok) Level.OK else Level.BAD)
                                    Spacer(Modifier.width(10.dp)); Text(n + ": " + if (ok) "поддерживается" else "НЕ поддерживается")
                                }
                            }
                        }
                        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { Text(stringResource(R.string.diag_notes)) } } }
                    }
                }
            }
        }
    }
}
