package app.profilebrowser.slot

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.core.content.ContextCompat

/** Каждый слот — отдельный Android-процесс со своей Activity (не alias) и своим каталогом данных WebView. */
object SlotControl {
    const val EXTRA_PROFILE = "profile_id"
    const val EXTRA_TASK = "task"
    const val TASK_LEAK = "leak"
    const val TASK_EXPORT_COOKIES = "export_cookies"

    val classes: List<Class<out Activity>> = listOf(
        BrowserSlot0Activity::class.java, BrowserSlot1Activity::class.java, BrowserSlot2Activity::class.java,
        BrowserSlot3Activity::class.java, BrowserSlot4Activity::class.java, BrowserSlot5Activity::class.java,
        BrowserSlot6Activity::class.java, BrowserSlot7Activity::class.java, BrowserSlot8Activity::class.java,
        BrowserSlot9Activity::class.java,
    )

    fun killAction(ctx: Context, slot: Int) = "${ctx.packageName}.KILL_SLOT_$slot"

    fun launch(ctx: Context, profileId: String, slot: Int, task: String? = null) {
        val i = Intent(ctx, classes[slot]).putExtra(EXTRA_PROFILE, profileId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (task != null) i.putExtra(EXTRA_TASK, task)
        ctx.startActivity(i)
    }

    /** Остановить процесс слота (если запущен). Вызывается из главного процесса. */
    fun kill(ctx: Context, slot: Int) {
        ctx.sendBroadcast(Intent(killAction(ctx, slot)).setPackage(ctx.packageName))
    }

    fun restart(ctx: Context, profileId: String, slot: Int) {
        kill(ctx, slot)
        Handler(Looper.getMainLooper()).postDelayed({ launch(ctx, profileId, slot) }, 900)
    }

    /** В слот-процессе: слушаем команду остановки. */
    fun registerKillReceiver(ctx: Context, slot: Int) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                SlotRuntime.activity?.finishAndRemoveTask()
                Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 250)
            }
        }
        ContextCompat.registerReceiver(ctx, r, IntentFilter(killAction(ctx, slot)), ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}

/** Состояние, общее для всего процесса слота. */
object SlotRuntime {
    @Volatile var boundSuffix: String? = null
    @Volatile var activity: Activity? = null
}

class BrowserSlot0Activity : BrowserActivity()
class BrowserSlot1Activity : BrowserActivity()
class BrowserSlot2Activity : BrowserActivity()
class BrowserSlot3Activity : BrowserActivity()
class BrowserSlot4Activity : BrowserActivity()
class BrowserSlot5Activity : BrowserActivity()
class BrowserSlot6Activity : BrowserActivity()
class BrowserSlot7Activity : BrowserActivity()
class BrowserSlot8Activity : BrowserActivity()
class BrowserSlot9Activity : BrowserActivity()
