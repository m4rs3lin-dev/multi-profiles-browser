package app.profilebrowser

import android.app.Application
import app.profilebrowser.data.Repo
import app.profilebrowser.slot.SlotControl

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val proc = getProcessName() ?: ""
        val slot = Regex(":slot(\\d+)$").find(proc)?.groupValues?.get(1)?.toIntOrNull()
        when {
            slot != null -> SlotControl.registerKillReceiver(this, slot)        // процесс профиля
            proc.endsWith(":diag") -> {}                                         // диагностика
            else -> Thread { Repo.get(this).cleanOrphans() }.start()             // главный процесс
        }
    }
}
