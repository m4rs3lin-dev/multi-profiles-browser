package app.profilebrowser.ui

import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.profilebrowser.R
import app.profilebrowser.data.AppJson
import app.profilebrowser.data.Backup
import app.profilebrowser.data.BackupPayload
import app.profilebrowser.data.MAX_PROFILES
import app.profilebrowser.data.Profile
import app.profilebrowser.data.ProxyEntry
import app.profilebrowser.data.Repo
import app.profilebrowser.slot.SlotControl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.util.UUID

private enum class SortBy { NAME, ACTIVITY, CREATED }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen(repo: Repo, onEdit: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val profiles by repo.profiles.collectAsState()
    val proxies by repo.proxies.collectAsState()
    val runtime by repo.runtime.collectAsState()
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(SortBy.NAME) }
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf<Profile?>(null) }
    var confirmDelete by remember { mutableStateOf<Profile?>(null) }
    var exportFor by remember { mutableStateOf<Profile?>(null) }
    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }
    var busy by remember { mutableStateOf(false) }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val b = pendingBytes; pendingBytes = null
        if (uri != null && b != null) {
            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(b) } }
                .onSuccess { Toast.makeText(ctx, R.string.export_done, Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(ctx, it.message, Toast.LENGTH_LONG).show() }
        }
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importBytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    }

    val allTags = profiles.flatMap { it.tags }.distinct().sorted()
    val shown = profiles.filter { p ->
        (query.isBlank() || listOf(p.name, p.notes, p.tags.joinToString(" ")).any { it.contains(query, true) }) &&
            (tagFilter == null || tagFilter in p.tags)
    }.let { l ->
        when (sort) {
            SortBy.NAME -> l.sortedBy { it.name.lowercase() }
            SortBy.ACTIVITY -> l.sortedByDescending { it.lastActiveAt }
            SortBy.CREATED -> l.sortedByDescending { it.createdAt }
        }
    }

    Scaffold(
        contentWindowInsets = TopInsets,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.profiles_title)) }, actions = {
                IconButton(onClick = { openDoc.launch(arrayOf("*/*")) }) { Icon(Icons.Default.FileOpen, stringResource(R.string.import_profile)) }
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Default.Sort, null) }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.sort_name)) }, onClick = { sort = SortBy.NAME; sortMenu = false })
                    DropdownMenuItem(text = { Text(stringResource(R.string.sort_activity)) }, onClick = { sort = SortBy.ACTIVITY; sortMenu = false })
                    DropdownMenuItem(text = { Text(stringResource(R.string.sort_created)) }, onClick = { sort = SortBy.CREATED; sortMenu = false })
                }
            })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                val d = repo.newProfileDraft(ctx.getString(R.string.new_profile_name, profiles.size + 1))
                if (d == null) Toast.makeText(ctx, ctx.getString(R.string.limit_reached, MAX_PROFILES), Toast.LENGTH_LONG).show()
                else { repo.saveProfile(d); onEdit(d.id) }
            }) { Icon(Icons.Default.Add, stringResource(R.string.new_profile)) }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(stringResource(R.string.search_hint)) })
            if (allTags.isNotEmpty()) Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                allTags.take(6).forEach { t -> FilterChip(selected = tagFilter == t, onClick = { tagFilter = if (tagFilter == t) null else t }, label = { Text(t) }) }
            }
            if (shown.isEmpty()) Text(stringResource(R.string.profiles_empty), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.outline)
            LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.id }) { p ->
                    val proxy = repo.getProxy(p.proxyId)
                    val shared = p.proxyId != null && repo.profilesUsingProxy(p.proxyId).size > 1
                    val rt = runtime[p.id]?.takeIf { System.currentTimeMillis() - it.at < 30_000 && it.state != "stopped" }?.state
                    var menu by remember { mutableStateOf(false) }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                                    if (p.tags.isNotEmpty()) Text(p.tags.joinToString(" · ") { "#$it" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                                val (stTxt, stCol) = when (rt) {
                                    "up" -> R.string.status_running to OkColor
                                    "down" -> R.string.status_proxy_down to BadColor
                                    "connecting" -> R.string.status_connecting to WarnColor
                                    "blocked" -> R.string.status_blocked to BadColor
                                    else -> R.string.status_stopped to MaterialTheme.colorScheme.outline
                                }
                                AssistChip(onClick = {}, label = { Text(stringResource(stTxt), color = stCol) })
                            }
                            Spacer(Modifier.height(4.dp))
                            val c = proxy?.check
                            Text(
                                if (proxy == null) stringResource(R.string.proxy_direct_line)
                                else proxy.label() + if (c?.ok == true) "  ·  ${c.ip}  ·  ${c.countryCode}  ·  ${c.latencyMs} ${stringResource(R.string.ms)}" else if (c != null) "  ·  ${stringResource(R.string.check_failed)}" else "  ·  ${stringResource(R.string.not_checked)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (shared) Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, null, tint = WarnColor); Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.proxy_shared_warning), color = WarnColor, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                stringResource(R.string.last_activity) + ": " + if (p.lastActiveAt == 0L) "—" else DateUtils.getRelativeTimeSpanString(p.lastActiveAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                            )
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalButton(onClick = { SlotControl.launch(ctx, p.id, p.slot) }) {
                                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.open))
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { onEdit(p.id) }) { Text(stringResource(R.string.edit)) }
                                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.leak_check_profile)) }, onClick = { menu = false; SlotControl.launch(ctx, p.id, p.slot, SlotControl.TASK_LEAK) })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.restart_profile)) }, onClick = { menu = false; SlotControl.restart(ctx, p.id, p.slot) })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.stop_profile)) }, onClick = { menu = false; SlotControl.kill(ctx, p.slot) })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.duplicate)) }, onClick = {
                                        menu = false
                                        if (repo.duplicate(p.id) == null) Toast.makeText(ctx, ctx.getString(R.string.limit_reached, MAX_PROFILES), Toast.LENGTH_LONG).show()
                                    })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.export_profile)) }, onClick = { menu = false; exportFor = p })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.wipe_profile)) }, onClick = { menu = false; confirmWipe = p })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.delete), color = BadColor) }, onClick = { menu = false; confirmDelete = p })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmWipe?.let { p ->
        AlertDialog(onDismissRequest = { confirmWipe = null }, title = { Text(stringResource(R.string.wipe_profile)) },
            text = { Text(stringResource(R.string.wipe_confirm, p.name)) },
            confirmButton = { TextButton(onClick = { repo.wipe(p.id); confirmWipe = null; Toast.makeText(ctx, R.string.wipe_done, Toast.LENGTH_SHORT).show() }) { Text(stringResource(R.string.wipe_profile)) } },
            dismissButton = { TextButton(onClick = { confirmWipe = null }) { Text(stringResource(R.string.cancel)) } })
    }
    confirmDelete?.let { p ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text(stringResource(R.string.delete)) },
            text = { Text(stringResource(R.string.delete_confirm, p.name)) },
            confirmButton = { TextButton(onClick = { repo.deleteProfile(p.id); confirmDelete = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) } })
    }

    // ---------- экспорт ----------
    exportFor?.let { p ->
        var pass by remember { mutableStateOf("") }; var withCookies by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { if (!busy) exportFor = null }, title = { Text(stringResource(R.string.export_profile)) },
            text = {
                Column {
                    Text(stringResource(R.string.export_warning), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.backup_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(withCookies, { withCookies = it }); Text(stringResource(R.string.export_cookies)) }
                    if (busy) Text(stringResource(R.string.working))
                }
            },
            confirmButton = {
                TextButton(enabled = pass.length >= 6 && !busy, onClick = {
                    busy = true
                    scope.launch {
                        val cookies = if (withCookies) collectCookies(ctx, repo, p) else null
                        val bytes = withContext(Dispatchers.Default) {
                            val proxy = repo.getProxy(p.proxyId)
                            Backup.encrypt(BackupPayload(
                                profile = p, proxy = proxy, login = proxy?.let { repo.secrets.login(it.id) } ?: "",
                                password = proxy?.let { repo.secrets.password(it.id) } ?: "", cookies = cookies,
                                bookmarks = runCatching { AppJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(app.profilebrowser.data.Bookmark.serializer()), File(repo.profileDataDir(p.id), "bookmarks.json").readText()) }.getOrDefault(emptyList()),
                            ), pass.toCharArray())
                        }
                        busy = false; exportFor = null; pendingBytes = bytes
                        createDoc.launch(p.name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_") + ".pbprofile")
                    }
                }) { Text(stringResource(R.string.export)) }
            },
            dismissButton = { TextButton(onClick = { exportFor = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
    }

    // ---------- импорт ----------
    importBytes?.let { bytes ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { importBytes = null }, title = { Text(stringResource(R.string.import_profile)) },
            text = { Column { Text(stringResource(R.string.import_hint)); OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.backup_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation()) } },
            confirmButton = {
                TextButton(onClick = {
                    val pl = Backup.decrypt(bytes, pass.toCharArray())
                    if (pl == null) { Toast.makeText(ctx, R.string.import_bad_password, Toast.LENGTH_LONG).show(); return@TextButton }
                    val slot = repo.freeSlot()
                    if (slot == null) { Toast.makeText(ctx, ctx.getString(R.string.limit_reached, MAX_PROFILES), Toast.LENGTH_LONG).show(); return@TextButton }
                    val id = UUID.randomUUID().toString().replace("-", "")
                    var proxyId: String? = null
                    pl.proxy?.let { px ->
                        val np = px.copy(id = UUID.randomUUID().toString().replace("-", ""), check = null)
                        repo.saveProxy(np, pl.login, pl.password); proxyId = np.id
                    }
                    repo.saveProfile(pl.profile.copy(id = id, slot = slot, generation = 0, proxyId = proxyId, lastActiveAt = 0, createdAt = System.currentTimeMillis()))
                    val d = repo.profileDataDir(id)
                    if (pl.bookmarks.isNotEmpty()) File(d, "bookmarks.json").writeText(AppJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(app.profilebrowser.data.Bookmark.serializer()), pl.bookmarks))
                    pl.cookies?.let { c -> File(d, "cookie_import.json").writeText(AppJson.encodeToString(MapSerializer(String.serializer(), String.serializer()), c)) }
                    importBytes = null
                    Toast.makeText(ctx, R.string.import_done, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.import_profile)) }
            },
            dismissButton = { TextButton(onClick = { importBytes = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** Запрашивает у процесса слота выгрузку кук и ждёт результат. */
private suspend fun collectCookies(ctx: android.content.Context, repo: Repo, p: Profile): Map<String, String>? {
    val f = File(repo.profileDataDir(p.id), "cookie_export.json")
    f.delete()
    SlotControl.launch(ctx, p.id, p.slot, SlotControl.TASK_EXPORT_COOKIES)
    repeat(40) {
        delay(500)
        if (f.exists() && f.length() > 0) {
            delay(150)
            return runCatching { AppJson.decodeFromString(MapSerializer(String.serializer(), String.serializer()), f.readText()) }.getOrNull().also { f.delete() }
        }
    }
    return null
}
