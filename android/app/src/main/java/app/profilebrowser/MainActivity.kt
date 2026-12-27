package app.profilebrowser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.profilebrowser.data.Repo
import app.profilebrowser.ui.AppTheme
import app.profilebrowser.ui.MainApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = Repo.get(this)
        setContent {
            val s by repo.settings.collectAsState()
            AppTheme(s.theme) { MainApp(repo) }
        }
    }
}
