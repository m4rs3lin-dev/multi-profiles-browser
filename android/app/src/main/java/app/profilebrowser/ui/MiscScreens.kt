package app.profilebrowser.ui

import android.content.Intent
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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.profilebrowser.R
import app.profilebrowser.data.Repo
import app.profilebrowser.slot.DiagnosticsActivity
import app.profilebrowser.slot.SlotControl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckScreen(repo: Repo) {
    val ctx = LocalContext.current
    val profiles by repo.profiles.collectAsState()
    Scaffold(contentWindowInsets = TopInsets, topBar = { TopAppBar(title = { Text(stringResource(R.string.leak_title)) }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.leak_intro))
            Text(stringResource(R.string.leak_pick_profile), style = MaterialTheme.typography.titleSmall)
            if (profiles.isEmpty()) Text(stringResource(R.string.profiles_empty), color = MaterialTheme.colorScheme.outline)
            profiles.forEach { p ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        FilledTonalButton(onClick = { SlotControl.launch(ctx, p.id, p.slot, SlotControl.TASK_LEAK) }) { Text(stringResource(R.string.leak_run)) }
                    }
                }
            }
            Text(stringResource(R.string.leak_external), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { ctx.startActivity(Intent(ctx, DiagnosticsActivity::class.java)) }) { Text(stringResource(R.string.diag_title)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(repo: Repo, onNav: (String) -> Unit) {
    val s by repo.settings.collectAsState()
    Scaffold(contentWindowInsets = TopInsets, topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
            listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark).forEach { (k, l) ->
                Row(Modifier.fillMaxWidth().selectable(s.theme == k, role = Role.RadioButton) { repo.saveSettings(s.copy(theme = k)) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(s.theme == k, null); Spacer(Modifier.width(8.dp)); Text(stringResource(l))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.settings_search), style = MaterialTheme.typography.titleSmall)
            listOf("ddg" to "DuckDuckGo", "startpage" to "Startpage", "bing" to "Bing", "google" to "Google").forEach { (k, l) ->
                Row(Modifier.fillMaxWidth().selectable(s.searchEngine == k, role = Role.RadioButton) { repo.saveSettings(s.copy(searchEngine = k)) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(s.searchEngine == k, null); Spacer(Modifier.width(8.dp)); Text(l)
                }
            }
            Text(stringResource(R.string.settings_search_note), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            ListItem(headlineContent = { Text(stringResource(R.string.limits_title)) }, leadingContent = { Icon(Icons.Default.Warning, null) }, modifier = Modifier.clickable { onNav("limits") })
            ListItem(headlineContent = { Text(stringResource(R.string.about_title)) }, modifier = Modifier.clickable { onNav("about") })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextScreen(title: Int, body: Int, onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(title)) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.about_title)) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Row(Modifier.padding(14.dp)) {
                    Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.about_legal), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(stringResource(R.string.about_body))
            Text(stringResource(R.string.about_privacy))
        }
    }
}
