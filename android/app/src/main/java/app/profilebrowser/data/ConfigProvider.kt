package app.profilebrowser.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import java.io.File

/**
 * Не экспортируется. Слот-процессы (отдельные процессы того же приложения) читают через него
 * конфигурацию профиля, включая расшифрованные данные прокси, и присылают статус/куки.
 * Единственный писатель данных — главный процесс.
 */
class ConfigProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val repo = Repo.get(context!!)
        val out = Bundle()
        when (method) {
            "launch_config" -> {
                val cfg = arg?.let { repo.buildLaunchConfig(it) }
                if (cfg != null) out.putString("json", AppJson.encodeToString(LaunchConfig.serializer(), cfg))
            }
            "touch" -> arg?.let { repo.touch(it) }
            "status" -> arg?.let { repo.reportStatus(it, extras?.getString("state") ?: "") }
            "cookies_export" -> if (arg != null) {
                File(repo.profileDataDir(arg), "cookie_export.json").writeText(extras?.getString("json") ?: "{}")
            }
        }
        return out
    }

    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
