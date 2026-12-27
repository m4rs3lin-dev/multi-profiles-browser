package app.profilebrowser.slot

import android.content.Intent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import app.profilebrowser.R
import app.profilebrowser.fp.Level
import app.profilebrowser.fp.Quality
import app.profilebrowser.net.TunnelState
import app.profilebrowser.ui.BadColor
import app.profilebrowser.ui.OkColor
import app.profilebrowser.ui.WarnColor
import androidx.compose.ui.graphics.Color

@Composable
fun BrowserRoot(vm: BrowserViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    val msg = vm.snack
    LaunchedEffect(msg) { if (msg != null) { snack.showSnackbar(ctx.getString(msg)); vm.snack = null } }

    BackHandler {
        when {
            vm.screen != Screen.BROWSER -> vm.screen = Screen.BROWSER
            vm.findVisible -> vm.closeFind()
            vm.currentTab()?.webView?.canGoBack() == true -> vm.currentTab()?.webView?.goBack()
            vm.tabs.size > 1 -> vm.currentTab()?.let { vm.closeTab(it) }
            else -> onClose()
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snack) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val reason = vm.blockedReason
            if (reason != null) { BlockedScreen(reason, onClose); return@Box }
            when (vm.screen) {
                Screen.BROWSER -> BrowserMain(vm, onClose)
                Screen.TABS -> TabsScreen(vm)
                Screen.BOOKMARKS -> BookmarksScreen(vm)
                Screen.HISTORY -> HistoryScreen(vm)
                Screen.DOWNLOADS -> DownloadsScreen(vm)
                Screen.LEAK -> LeakScreen(vm)
                Screen.INFO -> InfoScreen(vm)
            }
        }
    }
}

@Composable
private fun BlockedScreen(reason: Int, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.Warning, null, tint = BadColor, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.blocked_title), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(reason))
        Spacer(Modifier.height(16.dp))
        Button(onClick = onClose) { Text(stringResource(R.string.close_profile)) }
    }
}

@Composable
private fun BrowserMain(vm: BrowserViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val tab = vm.tabs.getOrNull(vm.current)
    val tunnel = vm.tunnelStateCompose
    var menu by remember { mutableStateOf(false) }
    var zoomDialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(tab?.url, editing) { if (!editing) text = tab?.url ?: "" }

    Column(Modifier.fillMaxSize()) {
        // ---- адресная строка
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tab?.incognito == true) Icon(Icons.Default.Security, stringResource(R.string.incognito), tint = MaterialTheme.colorScheme.tertiary)
            OutlinedTextField(
                value = text, onValueChange = { text = it; editing = true },
                modifier = Modifier.weight(1f).clickable { editing = true },
                singleLine = true, placeholder = { Text(stringResource(R.string.address_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { editing = false; tab?.let { vm.load(it, text) } }),
            )
            IconButton(onClick = { if ((tab?.progress ?: 100) < 100) tab?.webView?.stopLoading() else tab?.webView?.reload() }) {
                Icon(if ((tab?.progress ?: 100) < 100) Icons.Default.Close else Icons.Default.Refresh, null)
            }
        }
        if (tab != null && tab.progress in 1..99) LinearProgressIndicator(progress = { tab.progress / 100f }, modifier = Modifier.fillMaxWidth())

        // ---- баннер kill switch
        if (tunnel != TunnelState.UP) {
            Surface(color = if (tunnel == TunnelState.DOWN) BadColor else WarnColor, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (tunnel == TunnelState.DOWN) R.string.proxy_down_banner else R.string.proxy_connecting), color = Color.White, style = MaterialTheme.typography.titleSmall)
                        if (tunnel == TunnelState.DOWN && vm.tunnelError.isNotEmpty()) Text(vm.tunnelError, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { vm.retryTunnel() }) { Text(stringResource(R.string.retry), color = Color.White) }
                }
            }
        }
        // ---- поиск по странице
        if (vm.findVisible) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = vm.findQuery, onValueChange = { vm.find(it) }, modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text(stringResource(R.string.find_hint)) }, trailingIcon = { Text(vm.findCount, modifier = Modifier.padding(end = 8.dp)) })
                IconButton(onClick = { vm.findNext(false) }) { Icon(Icons.Default.KeyboardArrowUp, null) }
                IconButton(onClick = { vm.findNext(true) }) { Icon(Icons.Default.KeyboardArrowDown, null) }
                IconButton(onClick = { vm.closeFind() }) { Icon(Icons.Default.Close, null) }
            }
        }

        // ---- страница
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { FrameLayout(it) }, modifier = Modifier.fillMaxSize(),
                update = { fl ->
                    val wv = tab?.webView
                    if (fl.childCount != 1 || fl.getChildAt(0) !== wv) {
                        fl.removeAllViews()
                        if (wv != null) {
                            (wv.parent as? ViewGroup)?.removeView(wv)
                            fl.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                            wv.onResume()
                        }
                    }
                    fl.visibility = if (tunnel == TunnelState.UP) android.view.View.VISIBLE else android.view.View.INVISIBLE
                },
            )
            if (tunnel != TunnelState.UP) {
                Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Security, null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.killswitch_explain), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // ---- нижняя панель
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { tab?.webView?.goBack() }, enabled = tab?.canBack == true) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            IconButton(onClick = { tab?.webView?.goForward() }, enabled = tab?.canForward == true) { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) }
            IconButton(onClick = { tab?.let { vm.load(it, vm.profile.homepage) } }) { Icon(Icons.Default.Home, null) }
            TextButton(onClick = { vm.screen = Screen.TABS }) { Text("${vm.tabs.size}") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    @Composable fun item(label: Int, action: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { menu = false; action() })
                    item(R.string.menu_new_tab) { vm.newTab(vm.profile.homepage, false) }
                    item(R.string.menu_new_incognito) { vm.newTab(vm.profile.homepage, true) }
                    item(R.string.menu_find) { vm.findVisible = true }
                    item(R.string.menu_share) {
                        tab?.url?.takeIf { it.startsWith("http") }?.let {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it), null))
                        }
                    }
                    val bm = tab?.url?.let { vm.data.isBookmarked(it) } == true
                    item(if (bm) R.string.menu_bookmark_remove else R.string.menu_bookmark_add) { tab?.let { if (it.url.startsWith("http")) vm.data.toggleBookmark(it.url, it.title) } }
                    item(R.string.menu_bookmarks) { vm.screen = Screen.BOOKMARKS }
                    item(R.string.menu_history) { vm.screen = Screen.HISTORY }
                    item(R.string.menu_downloads) { vm.screen = Screen.DOWNLOADS }
                    item(R.string.menu_zoom) { zoomDialog = true }
                    item(R.string.menu_leak) { vm.screen = Screen.LEAK; vm.leak.run() }
                    item(R.string.menu_info) { vm.screen = Screen.INFO }
                    item(R.string.close_profile) { onClose() }
                }
            }
        }
    }

    if (zoomDialog) {
        var z by remember { mutableStateOf(vm.textZoom.toFloat()) }
        AlertDialog(onDismissRequest = { zoomDialog = false },
            title = { Text(stringResource(R.string.menu_zoom) + ": ${z.toInt()}%") },
            text = { Slider(value = z, onValueChange = { z = it; vm.setZoom(it.toInt() / 5 * 5) }, valueRange = 50f..200f) },
            confirmButton = { TextButton(onClick = { zoomDialog = false }) { Text(stringResource(R.string.ok)) } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubScreen(title: Int, vm: BrowserViewModel, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(title)) },
            navigationIcon = { IconButton(onClick = { vm.screen = Screen.BROWSER }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
            actions = { actions() })
        content()
    }
}

@Composable
private fun TabsScreen(vm: BrowserViewModel) {
    SubScreen(R.string.tabs_title, vm, actions = {
        IconButton(onClick = { vm.newTab(vm.profile.homepage, false); vm.screen = Screen.BROWSER }) { Icon(Icons.Default.Add, stringResource(R.string.menu_new_tab)) }
        IconButton(onClick = { vm.newTab(vm.profile.homepage, true); vm.screen = Screen.BROWSER }) { Icon(Icons.Default.Security, stringResource(R.string.menu_new_incognito)) }
    }) {
        LazyColumn {
            items(vm.tabs.toList(), key = { it.id }) { t ->
                ListItem(
                    headlineContent = { Text(t.title.ifBlank { stringResource(R.string.new_tab) }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(t.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { if (t.incognito) Icon(Icons.Default.Security, null) else if (vm.tabs.indexOf(t) == vm.current) Icon(Icons.Default.Check, null) },
                    trailingContent = { IconButton(onClick = { vm.closeTab(t) }) { Icon(Icons.Default.Close, null) } },
                    modifier = Modifier.clickable { vm.current = vm.tabs.indexOf(t); vm.screen = Screen.BROWSER },
                )
            }
        }
    }
}

@Composable
private fun BookmarksScreen(vm: BrowserViewModel) {
    SubScreen(R.string.menu_bookmarks, vm) {
        if (vm.data.bookmarks.isEmpty()) Text(stringResource(R.string.empty_list), Modifier.padding(16.dp))
        LazyColumn {
            items(vm.data.bookmarks.toList(), key = { it.url }) { b ->
                ListItem(headlineContent = { Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, supportingContent = { Text(b.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = { IconButton(onClick = { vm.data.removeBookmark(b) }) { Icon(Icons.Default.Close, null) } },
                    modifier = Modifier.clickable { vm.currentTab()?.let { t -> vm.load(t, b.url) }; vm.screen = Screen.BROWSER })
            }
        }
    }
}

@Composable
private fun HistoryScreen(vm: BrowserViewModel) {
    SubScreen(R.string.menu_history, vm, actions = { TextButton(onClick = { vm.data.clearHistory() }) { Text(stringResource(R.string.clear)) } }) {
        if (vm.data.history.isEmpty()) Text(stringResource(R.string.empty_list), Modifier.padding(16.dp))
        LazyColumn {
            items(vm.data.history.take(500)) { h ->
                ListItem(headlineContent = { Text(h.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, supportingContent = { Text(h.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { vm.currentTab()?.let { t -> vm.load(t, h.url) }; vm.screen = Screen.BROWSER })
            }
        }
    }
}

@Composable
private fun DownloadsScreen(vm: BrowserViewModel) {
    val ctx = LocalContext.current
    SubScreen(R.string.menu_downloads, vm) {
        if (vm.downloads.isEmpty()) Text(stringResource(R.string.empty_list), Modifier.padding(16.dp))
        LazyColumn {
            items(vm.downloads.toList()) { d ->
                ListItem(
                    headlineContent = { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        when (d.state) {
                            "run" -> Column {
                                if (d.total > 0) LinearProgressIndicator(progress = { (d.bytes.toFloat() / d.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text("${d.bytes / 1024} KB")
                            }
                            "done" -> Text(stringResource(R.string.download_done) + " · ${d.bytes / 1024} KB")
                            else -> Text(stringResource(R.string.download_failed) + ": " + d.error, color = BadColor)
                        }
                    },
                    trailingContent = {
                        if (d.state == "done") IconButton(onClick = {
                            d.file?.let { f ->
                                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                                val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "*/*"
                                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
                            }
                        }) { Icon(Icons.Default.Download, null) }
                    },
                )
            }
        }
    }
}

@Composable
fun LevelIcon(level: Level) {
    val (c, ic) = when (level) {
        Level.OK -> OkColor to Icons.Default.Check
        Level.INFO -> MaterialTheme.colorScheme.primary to Icons.Default.Security
        Level.WARN -> WarnColor to Icons.Default.Warning
        Level.BAD -> BadColor to Icons.Default.Close
    }
    Icon(ic, null, tint = c)
}

@Composable
private fun LeakScreen(vm: BrowserViewModel) {
    val lk = vm.leak
    SubScreen(R.string.leak_title, vm, actions = {
        IconButton(onClick = { lk.run() }, enabled = !lk.running) { Icon(Icons.Default.Refresh, stringResource(R.string.leak_run)) }
    }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.leak_intro), style = MaterialTheme.typography.bodyMedium)
                        if (lk.running) { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.leak_running)) }
                        if (lk.error.isNotEmpty()) Text(lk.error, color = BadColor)
                    }
                }
            }
            items(lk.rows.toList()) { r ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        LevelIcon(r.level)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(stringResource(r.label), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.leak_expected) + ": " + r.expected, style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.leak_actual) + ": " + r.actual, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoScreen(vm: BrowserViewModel) {
    val cfg = vm.cfg
    SubScreen(R.string.info_title, vm) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(vm.profile.name, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.info_proxy) + ": " + (cfg.proxy?.label() ?: "DIRECT"))
                        Text(stringResource(R.string.info_ip) + ": " + cfg.proxyIp.ifEmpty { "—" } + " " + cfg.proxyCountry)
                        Text(stringResource(R.string.info_tunnel) + ": " + vm.tunnelStateCompose.name + (vm.proxy?.let { " · 127.0.0.1:${it.port}" } ?: ""))
                        Text(stringResource(R.string.info_tz) + ": " + cfg.effectiveTimezone + " · " + cfg.effectiveLanguages.joinToString(","))
                        Text(stringResource(R.string.info_engine) + ": " + vm.engineVersion)
                        Text("MULTI_PROFILE: " + vm.multiProfile + " · PROXY_OVERRIDE: " + vm.proxyOverrideSupported + " · DOCUMENT_START_SCRIPT: " + vm.docStartSupported)
                        Text("UA: " + vm.spec.ua, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(Quality.report(cfg, vm.engineVersion, vm.docStartSupported,
                androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))) { f ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp)) {
                        LevelIcon(f.level); Spacer(Modifier.width(10.dp))
                        Column {
                            Text(stringResource(f.title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(f.detail, *f.args.toTypedArray()), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
