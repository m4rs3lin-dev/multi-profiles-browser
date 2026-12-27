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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.profilebrowser.R
import app.profilebrowser.data.GeoMode
import app.profilebrowser.data.Profile
import app.profilebrowser.data.ProxyEntry
import app.profilebrowser.data.ProxyType
import app.profilebrowser.data.Repo
import app.profilebrowser.data.WebRtcMode
import app.profilebrowser.fp.DevicePresets
import app.profilebrowser.fp.EngineInfo
import app.profilebrowser.fp.Quality
import app.profilebrowser.fp.Ua
import app.profilebrowser.net.ProxyParser
import app.profilebrowser.slot.SlotControl
import app.profilebrowser.slot.LevelIcon
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.random.Random

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(repo: Repo, id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val stored = repo.getProfile(id)
    if (stored == null) { onBack(); return }
    var p by remember { mutableStateOf(stored) }
    var tab by remember { mutableIntStateOf(0) }
    val runtime by repo.runtime.collectAsState()
    val running = runtime[id]?.let { System.currentTimeMillis() - it.at < 30_000 && it.state != "stopped" } == true
    fun upd(np: Profile) { p = np; repo.saveProfile(np) }

    Scaffold(topBar = {
        TopAppBar(title = { Text(p.name) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                listOf(R.string.tab_main, R.string.tab_proxy, R.string.tab_fp, R.string.tab_net).forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(t)) })
                }
            }
            if (running) Card(Modifier.fillMaxWidth().padding(12.dp, 8.dp, 12.dp, 0.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.restart_needed), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { SlotControl.restart(ctx, p.id, p.slot) }) { Text(stringResource(R.string.restart_profile)) }
                }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (tab) {
                    0 -> MainTab(p, ::upd)
                    1 -> ProxyTab(repo, p, ::upd)
                    2 -> FingerprintTab(repo, p, ::upd)
                    else -> NetworkTab(p, ::upd)
                }
            }
        }
    }
}

@Composable
private fun MainTab(p: Profile, upd: (Profile) -> Unit) {
    OutlinedTextField(p.name, { upd(p.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_name)) }, singleLine = true)
    OutlinedTextField(p.tags.joinToString(", "), { s -> upd(p.copy(tags = s.split(",").map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }.distinct())) },
        Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_tags)) }, singleLine = true)
    OutlinedTextField(p.homepage, { upd(p.copy(homepage = it.trim())) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_homepage)) }, singleLine = true)
    OutlinedTextField(p.notes, { upd(p.copy(notes = it)) }, Modifier.fillMaxWidth().height(140.dp), label = { Text(stringResource(R.string.field_notes)) })
    Text(stringResource(R.string.profile_slot_info, p.slot + 1, p.dataSuffix()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
}

@Composable
private fun ProxyTab(repo: Repo, p: Profile, upd: (Profile) -> Unit) {
    val proxies by repo.proxies.collectAsState()
    val scope = rememberCoroutineScope()
    var paste by remember { mutableStateOf("") }
    var pasteErr by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val sel = proxies.firstOrNull { it.id == p.proxyId }

    Text(stringResource(R.string.proxy_binding_hint), style = MaterialTheme.typography.bodySmall)
    ProxyRadio(selected = p.proxyId == null, label = stringResource(R.string.proxy_direct_option)) { upd(p.copy(proxyId = null)) }
    if (p.proxyId == null) Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Warning, null, tint = WarnColor); Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.direct_warning), color = WarnColor, style = MaterialTheme.typography.bodySmall)
    }
    proxies.forEach { px ->
        val others = repo.profilesUsingProxy(px.id).filter { it.id != p.id }
        ProxyRadio(selected = p.proxyId == px.id, label = "${px.name} — ${px.label()}" + (px.check?.takeIf { it.ok }?.let { " (${it.ip}, ${it.countryCode})" } ?: "")) { upd(p.copy(proxyId = px.id)) }
        if (others.isNotEmpty() && p.proxyId == px.id) Text(stringResource(R.string.proxy_shared_with, others.joinToString { it.name }), color = WarnColor, style = MaterialTheme.typography.bodySmall)
    }
    OutlinedTextField(paste, { paste = it; pasteErr = false }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.proxy_paste)) }, singleLine = true, isError = pasteErr,
        supportingText = { Text(stringResource(R.string.proxy_formats)) })
    OutlinedButton(onClick = {
        val pp = ProxyParser.parse(paste)
        if (pp == null) pasteErr = true else {
            val e = ProxyEntry(UUID.randomUUID().toString().replace("-", ""), "${pp.host}:${pp.port}", pp.type, pp.host, pp.port)
            repo.saveProxy(e, pp.login, pp.password); upd(p.copy(proxyId = e.id)); paste = ""
        }
    }, enabled = paste.isNotBlank()) { Text(stringResource(R.string.proxy_add_assign)) }

    if (sel != null) {
        Button(onClick = {
            checking = true
            scope.launch {
                ProxyChecks.check(repo, sel); checking = false
            }
        }, enabled = !checking) { Text(stringResource(if (checking) R.string.checking else R.string.proxy_check)) }
        ProxyCheckCard(sel)
        if (sel.check?.ok == true && !p.fp.autoLocale) Text(stringResource(R.string.autolocale_off_hint), style = MaterialTheme.typography.bodySmall, color = WarnColor)
    }
}

@Composable
private fun ProxyRadio(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null); Spacer(Modifier.width(8.dp)); Text(label)
    }
}

@Composable
fun ProxyCheckCard(px: ProxyEntry) {
    val c = px.check ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            if (c.ok) {
                Text("IP: ${c.ip}", style = MaterialTheme.typography.titleSmall)
                Text("${stringResource(R.string.country)}: ${c.country} (${c.countryCode}) ${c.city}")
                Text("ISP: ${c.isp}")
                Text("${stringResource(R.string.timezone)}: ${c.timezone}")
                Text("${stringResource(R.string.latency)}: ${c.latencyMs} ${stringResource(R.string.ms)}")
            } else Text(stringResource(R.string.check_failed) + ": " + c.error, color = BadColor)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FingerprintTab(repo: Repo, p: Profile, upd: (Profile) -> Unit) {
    val ctx = LocalContext.current
    val fp = p.fp
    val preset = DevicePresets.byId(fp.presetId)
    var presetMenu by remember { mutableStateOf(false) }
    val engine = remember { EngineInfo.version(ctx) }

    Text(stringResource(R.string.fp_preset_hint), style = MaterialTheme.typography.bodySmall)
    Box2 {
        OutlinedButton(onClick = { presetMenu = true }, Modifier.fillMaxWidth()) { Text(preset.title + " · Android " + preset.androidVersion) }
        DropdownMenu(presetMenu, { presetMenu = false }) {
            DevicePresets.all.forEach { d ->
                DropdownMenuItem(text = { Text("${d.title} · Android ${d.androidVersion} · ${d.gpu}") }, onClick = {
                    presetMenu = false
                    upd(p.copy(fp = fp.copy(presetId = d.id, cores = d.cores, memoryGb = d.defaultMemory)))   // зависимые значения сбрасываются на совместимые
                })
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("SoC: ${preset.soc}")
            Text("GPU / WebGL: ${preset.glVendor} / ${preset.glRenderer}")
            Text("${stringResource(R.string.fp_screen)}: ${preset.cssWidth}×${preset.cssHeight} @${preset.dpr}x, touch ${preset.touchPoints}")
            Text("${stringResource(R.string.fp_cores)}: ${preset.cores} (${stringResource(R.string.fp_locked)})")
            Text("UA: " + Ua.build(Ua.effectiveMajor(fp, engine)), style = MaterialTheme.typography.bodySmall)
        }
    }
    Text(stringResource(R.string.fp_memory), style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        preset.memoryOptions.forEach { m -> FilterChip(selected = fp.memoryGb == m, onClick = { upd(p.copy(fp = fp.copy(memoryGb = m))) }, label = { Text("$m GB") }) }
    }
    SwitchRow(stringResource(R.string.fp_match_engine, EngineInfo.major(engine)), fp.chromeMajor == 0) {
        upd(p.copy(fp = fp.copy(chromeMajor = if (it) 0 else EngineInfo.major(engine) - 2)))
    }
    if (fp.chromeMajor != 0) OutlinedTextField(fp.chromeMajor.toString(), { s -> s.toIntOrNull()?.let { upd(p.copy(fp = fp.copy(chromeMajor = it.coerceIn(100, 200)))) } },
        Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.fp_chrome_major)) }, singleLine = true,
        supportingText = { Text(stringResource(R.string.fp_chrome_mismatch_hint), color = WarnColor) })

    SwitchRow(stringResource(R.string.fp_canvas), fp.canvasNoise) { upd(p.copy(fp = fp.copy(canvasNoise = it))) }
    SwitchRow(stringResource(R.string.fp_audio), fp.audioNoise) { upd(p.copy(fp = fp.copy(audioNoise = it))) }
    SwitchRow(stringResource(R.string.fp_battery), fp.batteryApi) { upd(p.copy(fp = fp.copy(batteryApi = it))) }
    SwitchRow(stringResource(R.string.fp_block_webrtc), fp.webrtc == WebRtcMode.BLOCK) { upd(p.copy(fp = fp.copy(webrtc = if (it) WebRtcMode.BLOCK else WebRtcMode.ALLOW))) }
    OutlinedButton(onClick = { upd(p.copy(fp = fp.copy(seed = Random.nextLong(1, Int.MAX_VALUE.toLong())))) }) { Text(stringResource(R.string.fp_reseed)) }

    Text(stringResource(R.string.fp_locale), style = MaterialTheme.typography.titleSmall)
    SwitchRow(stringResource(R.string.fp_auto_locale), fp.autoLocale) { upd(p.copy(fp = fp.copy(autoLocale = it))) }
    OutlinedTextField(fp.timezone, { upd(p.copy(fp = fp.copy(timezone = it.trim()))) }, Modifier.fillMaxWidth(), enabled = !fp.autoLocale, label = { Text(stringResource(R.string.timezone)) }, singleLine = true)
    OutlinedTextField(fp.languages.joinToString(","), { s -> upd(p.copy(fp = fp.copy(languages = s.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("en-US") }))) },
        Modifier.fillMaxWidth(), enabled = !fp.autoLocale, label = { Text(stringResource(R.string.fp_languages)) }, singleLine = true)

    Text(stringResource(R.string.fp_geo), style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(fp.geo == GeoMode.BLOCK, { upd(p.copy(fp = fp.copy(geo = GeoMode.BLOCK))) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.geo_block)) }
        SegmentedButton(fp.geo == GeoMode.SPOOF, { upd(p.copy(fp = fp.copy(geo = GeoMode.SPOOF))) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.geo_spoof)) }
    }
    if (fp.geo == GeoMode.SPOOF) {
        SwitchRow(stringResource(R.string.geo_from_proxy), fp.geoFromProxy) { upd(p.copy(fp = fp.copy(geoFromProxy = it))) }
        if (!fp.geoFromProxy) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(fp.geoLat.toString(), { s -> s.toDoubleOrNull()?.let { upd(p.copy(fp = fp.copy(geoLat = it.coerceIn(-90.0, 90.0)))) } }, Modifier.weight(1f), label = { Text("lat") }, singleLine = true)
            OutlinedTextField(fp.geoLon.toString(), { s -> s.toDoubleOrNull()?.let { upd(p.copy(fp = fp.copy(geoLon = it.coerceIn(-180.0, 180.0)))) } }, Modifier.weight(1f), label = { Text("lon") }, singleLine = true)
        }
        Text(stringResource(R.string.geo_note), style = MaterialTheme.typography.bodySmall)
    }

    // ---- отчёт о качестве маскировки
    Text(stringResource(R.string.quality_title), style = MaterialTheme.typography.titleMedium)
    val cfg = repo.buildLaunchConfig(p.id)
    if (cfg != null) Quality.report(cfg, engine, null, null).forEach { f ->
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp)) {
                LevelIcon(f.level); Spacer(Modifier.width(10.dp))
                Column { Text(stringResource(f.title), style = MaterialTheme.typography.titleSmall); Text(stringResource(f.detail, *f.args.toTypedArray()), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable private fun Box2(content: @Composable () -> Unit) = androidx.compose.foundation.layout.Box { content() }

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
private fun NetworkTab(p: Profile, upd: (Profile) -> Unit) {
    val n = p.net
    SwitchRow(stringResource(R.string.net_3p_cookies), n.blockThirdPartyCookies) { upd(p.copy(net = n.copy(blockThirdPartyCookies = it))) }
    SwitchRow(stringResource(R.string.net_trackers), n.blockTrackers) { upd(p.copy(net = n.copy(blockTrackers = it))) }
    SwitchRow(stringResource(R.string.net_autofill), n.disableAutofill) { upd(p.copy(net = n.copy(disableAutofill = it))) }
    SwitchRow(stringResource(R.string.net_killswitch), true, enabled = false) {}
    Text(stringResource(R.string.net_killswitch_desc), style = MaterialTheme.typography.bodySmall)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.net_path_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.net_path_body), style = MaterialTheme.typography.bodySmall)
        }
    }
}
