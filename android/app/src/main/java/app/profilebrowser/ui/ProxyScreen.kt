package app.profilebrowser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.profilebrowser.R
import app.profilebrowser.data.ProxyCheck
import app.profilebrowser.data.ProxyEntry
import app.profilebrowser.data.ProxyType
import app.profilebrowser.data.Repo
import app.profilebrowser.net.ProxyChecker
import app.profilebrowser.net.ProxyParser
import app.profilebrowser.net.UpstreamConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID

object ProxyChecks {
    /** Реальный запрос через туннель выбранного прокси; результат сохраняется в репозитории. */
    suspend fun check(repo: Repo, e: ProxyEntry): ProxyCheck = withContext(Dispatchers.IO) {
        val cfg = UpstreamConfig(e.type, e.host, e.port, repo.secrets.login(e.id), repo.secrets.password(e.id))
        ProxyChecker.check(cfg).also { repo.setCheck(e.id, it) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxyScreen(repo: Repo) {
    val scope = rememberCoroutineScope()
    val proxies by repo.proxies.collectAsState()
    val profiles by repo.profiles.collectAsState()
    val checking = remember { mutableStateListOf<String>() }
    var editing by remember { mutableStateOf<ProxyEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var bulk by remember { mutableStateOf(false) }
    var directResult by remember { mutableStateOf<ProxyCheck?>(null) }
    var directBusy by remember { mutableStateOf(false) }

    fun runCheck(e: ProxyEntry) = scope.launch { checking.add(e.id); ProxyChecks.check(repo, e); checking.remove(e.id) }

    Scaffold(contentWindowInsets = TopInsets,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.proxies_title)) }, actions = {
                IconButton(onClick = { bulk = true }) { Icon(Icons.Default.PlaylistAdd, stringResource(R.string.proxy_bulk)) }
                IconButton(onClick = {
                    val sem = Semaphore(4)
                    scope.launch { proxies.map { e -> async { sem.withPermit { checking.add(e.id); ProxyChecks.check(repo, e); checking.remove(e.id) } } }.awaitAll() }
                }) { Icon(Icons.Default.Refresh, stringResource(R.string.proxy_check_all)) }
            })
        },
        floatingActionButton = { FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Default.Add, stringResource(R.string.proxy_add)) } },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.proxy_manager_hint), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            directBusy = true
                            scope.launch { directResult = withContext(Dispatchers.IO) { ProxyChecker.check(UpstreamConfig(ProxyType.DIRECT, "", 0)) }; directBusy = false }
                        }, enabled = !directBusy) { Text(stringResource(R.string.check_direct_ip)) }
                        directResult?.let { c ->
                            if (c.ok) Text("IP ${c.ip} · ${c.countryCode} · ${c.isp} · ${c.latencyMs} ${stringResource(R.string.ms)}") else Text(c.error, color = BadColor)
                        }
                    }
                }
            }
            if (proxies.isEmpty()) item { Text(stringResource(R.string.proxies_empty), color = MaterialTheme.colorScheme.outline) }
            items(proxies, key = { it.id }) { e ->
                val users = profiles.filter { it.proxyId == e.id }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.name, style = MaterialTheme.typography.titleMedium)
                                Text(e.label() + if (e.hasAuth) "  🔒" else "", style = MaterialTheme.typography.bodySmall)
                            }
                            if (e.id in checking) CircularProgressIndicator(Modifier.width(24.dp).height(24.dp), strokeWidth = 2.dp)
                            else IconButton(onClick = { runCheck(e) }) { Icon(Icons.Default.Refresh, stringResource(R.string.proxy_check)) }
                            IconButton(onClick = { editing = e }) { Icon(Icons.Default.Edit, null) }
                            IconButton(onClick = { repo.deleteProxy(e.id) }) { Icon(Icons.Default.Delete, null) }
                        }
                        val c = e.check
                        if (c == null) Text(stringResource(R.string.not_checked), style = MaterialTheme.typography.bodySmall)
                        else if (c.ok) Text("IP ${c.ip} · ${c.country} · ${c.isp} · ${c.latencyMs} ${stringResource(R.string.ms)}", style = MaterialTheme.typography.bodyMedium, color = OkColor)
                        else Text(stringResource(R.string.check_failed) + ": " + c.error, style = MaterialTheme.typography.bodyMedium, color = BadColor)
                        if (users.isNotEmpty()) Text(stringResource(R.string.used_by) + ": " + users.joinToString { it.name }, style = MaterialTheme.typography.bodySmall)
                        if (users.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null, tint = WarnColor); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.proxy_shared_warning), color = WarnColor, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    if (adding || editing != null) ProxyDialog(repo, editing, onDismiss = { adding = false; editing = null }) { saved -> runCheck(saved) }
    if (bulk) BulkDialog(repo, onDismiss = { bulk = false }) { list -> list.forEach { runCheck(it) } }
}

@Composable
private fun ProxyDialog(repo: Repo, existing: ProxyEntry?, onDismiss: () -> Unit, onSaved: (ProxyEntry) -> Unit) {
    var type by remember { mutableStateOf(existing?.type ?: ProxyType.HTTP) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var host by remember { mutableStateOf(existing?.host ?: "") }
    var port by remember { mutableStateOf(existing?.port?.toString() ?: "") }
    var login by remember { mutableStateOf(existing?.let { repo.secrets.login(it.id) } ?: "") }
    var pass by remember { mutableStateOf(existing?.let { repo.secrets.password(it.id) } ?: "") }
    var paste by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(if (existing == null) R.string.proxy_add else R.string.edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                OutlinedTextField(paste, { s ->
                    paste = s
                    ProxyParser.parse(s)?.let { pp -> type = pp.type; host = pp.host; port = pp.port.toString(); login = pp.login; pass = pp.password; if (name.isBlank()) name = "${pp.host}:${pp.port}" }
                }, label = { Text(stringResource(R.string.proxy_paste)) }, singleLine = true, supportingText = { Text(stringResource(R.string.proxy_formats)) })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ProxyType.HTTP, ProxyType.HTTPS, ProxyType.SOCKS5).forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t.name) }) }
                }
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true)
                OutlinedTextField(host, { host = it.trim() }, label = { Text(stringResource(R.string.proxy_host)) }, singleLine = true, isError = err && host.isBlank())
                OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.proxy_port)) }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number), isError = err && port.toIntOrNull() == null)
                OutlinedTextField(login, { login = it }, label = { Text(stringResource(R.string.proxy_login)) }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.proxy_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val pt = port.toIntOrNull()
                if (host.isBlank() || pt == null || pt !in 1..65535) { err = true; return@TextButton }
                val e = ProxyEntry(existing?.id ?: UUID.randomUUID().toString().replace("-", ""), name.ifBlank { "$host:$pt" }, type, host, pt, check = null)
                repo.saveProxy(e, login, pass); onSaved(e); onDismiss()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun BulkDialog(repo: Repo, onDismiss: () -> Unit, onDone: (List<ProxyEntry>) -> Unit) {
    var text by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ProxyType.HTTP) }
    var result by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.proxy_bulk)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.proxy_bulk_hint), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ProxyType.HTTP, ProxyType.HTTPS, ProxyType.SOCKS5).forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t.name) }) }
                }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(200.dp), label = { Text(stringResource(R.string.proxy_list)) })
                result?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val added = mutableListOf<ProxyEntry>(); var bad = 0
                text.lines().filter { it.isNotBlank() }.forEach { line ->
                    val pp = ProxyParser.parse(line, type)
                    if (pp == null || pp.type == ProxyType.DIRECT) bad++ else {
                        val e = ProxyEntry(UUID.randomUUID().toString().replace("-", ""), "${pp.host}:${pp.port}", pp.type, pp.host, pp.port)
                        repo.saveProxy(e, pp.login, pp.password); added.add(e)
                    }
                }
                onDone(added)
                if (bad == 0) onDismiss() else result = "OK: ${added.size}, ✗: $bad"
            }) { Text(stringResource(R.string.proxy_import_check)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
