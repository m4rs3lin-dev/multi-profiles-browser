package app.profilebrowser.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.profilebrowser.R
import app.profilebrowser.data.Repo

val TopInsets: WindowInsets @Composable get() = WindowInsets.statusBars

@Composable
fun MainApp(repo: Repo) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val tops = listOf(
        Triple("profiles", R.string.nav_profiles, Icons.Default.Group),
        Triple("proxies", R.string.nav_proxies, Icons.Default.Dns),
        Triple("check", R.string.nav_check, Icons.Default.VerifiedUser),
        Triple("settings", R.string.nav_settings, Icons.Default.Settings),
    )
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (route in tops.map { it.first }) NavigationBar {
                tops.forEach { (r, label, icon) ->
                    NavigationBarItem(selected = route == r, onClick = {
                        nav.navigate(r) { popUpTo("profiles") { saveState = true }; launchSingleTop = true; restoreState = true }
                    }, icon = { Icon(icon, null) }, label = { Text(stringResource(label)) })
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "profiles", modifier = Modifier.padding(bottom = pad.calculateBottomPadding())) {
            composable("profiles") { ProfilesScreen(repo, onEdit = { nav.navigate("editor/$it") }) }
            composable("proxies") { ProxyScreen(repo) }
            composable("check") { CheckScreen(repo) }
            composable("settings") { SettingsScreen(repo, onNav = { nav.navigate(it) }) }
            composable("editor/{id}") { e -> EditorScreen(repo, e.arguments?.getString("id") ?: "", onBack = { nav.popBackStack() }) }
            composable("limits") { TextScreen(R.string.limits_title, R.string.limits_body, onBack = { nav.popBackStack() }) }
            composable("about") { AboutScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
