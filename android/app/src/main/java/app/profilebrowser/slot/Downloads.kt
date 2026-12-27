package app.profilebrowser.slot

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

class DownloadItem(val url: String, val name: String) {
    var state by mutableStateOf("run")   // run | done | fail
    var bytes by mutableLongStateOf(0)
    var total by mutableLongStateOf(-1)
    var file: File? = null
    var error by mutableStateOf("")
}

/** Загрузка идёт через локальный прокси профиля (а не через системный DownloadManager, который обошёл бы прокси). */
object Downloader {
    fun run(item: DownloadItem, dir: File, localPort: Int?, ua: String, cookie: String?) {
        try {
            val proxy = if (localPort != null) Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", localPort)) else Proxy.NO_PROXY
            val c = URL(item.url).openConnection(proxy) as HttpURLConnection
            c.connectTimeout = 20000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", ua)
            if (!cookie.isNullOrEmpty()) c.setRequestProperty("Cookie", cookie)
            c.connect()
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            item.total = c.contentLengthLong
            var f = File(dir, item.name.replace('/', '_')); var n = 1
            while (f.exists()) { f = File(dir, "${f.nameWithoutExtension.substringBefore(" (")} (${n++}).${f.extension}") }
            c.inputStream.use { i -> f.outputStream().use { o ->
                val b = ByteArray(32768)
                while (true) { val r = i.read(b); if (r < 0) break; o.write(b, 0, r); item.bytes += r }
            } }
            item.file = f; item.state = "done"
        } catch (e: Exception) {
            item.error = e.message ?: e.javaClass.simpleName; item.state = "fail"
        }
    }
}
