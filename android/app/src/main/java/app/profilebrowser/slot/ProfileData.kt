package app.profilebrowser.slot

import androidx.compose.runtime.mutableStateListOf
import app.profilebrowser.data.AppJson
import app.profilebrowser.data.Bookmark
import app.profilebrowser.data.HistoryItem
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.concurrent.Executors

/** История и закладки одного профиля. Пишет только процесс слота; главный процесс может лишь удалить файлы. */
class ProfileData(private val dir: File) {
    val history = mutableStateListOf<HistoryItem>()
    val bookmarks = mutableStateListOf<Bookmark>()
    private val io = Executors.newSingleThreadExecutor()

    init {
        runCatching { history.addAll(AppJson.decodeFromString(ListSerializer(HistoryItem.serializer()), File(dir, "history.json").readText())) }
        runCatching { bookmarks.addAll(AppJson.decodeFromString(ListSerializer(Bookmark.serializer()), File(dir, "bookmarks.json").readText())) }
    }

    fun addHistory(url: String, title: String) {
        if (history.firstOrNull()?.url == url) history.removeAt(0)
        history.add(0, HistoryItem(url, title.ifBlank { url }, System.currentTimeMillis()))
        while (history.size > 1500) history.removeAt(history.size - 1)
        saveHistory()
    }

    fun clearHistory() { history.clear(); saveHistory() }
    fun removeHistory(i: HistoryItem) { history.remove(i); saveHistory() }

    fun isBookmarked(url: String) = bookmarks.any { it.url == url }
    fun toggleBookmark(url: String, title: String) {
        val ex = bookmarks.firstOrNull { it.url == url }
        if (ex != null) bookmarks.remove(ex) else bookmarks.add(0, Bookmark(url, title.ifBlank { url }, System.currentTimeMillis()))
        saveBookmarks()
    }
    fun removeBookmark(b: Bookmark) { bookmarks.remove(b); saveBookmarks() }

    private fun saveHistory() { val snap = history.toList(); io.execute { runCatching { File(dir, "history.json").writeText(AppJson.encodeToString(ListSerializer(HistoryItem.serializer()), snap)) } } }
    private fun saveBookmarks() { val snap = bookmarks.toList(); io.execute { runCatching { File(dir, "bookmarks.json").writeText(AppJson.encodeToString(ListSerializer(Bookmark.serializer()), snap)) } } }
}

object Trackers {
    private val hosts = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com", "googletagmanager.com",
        "googletagservices.com", "adservice.google.com", "facebook.net", "connect.facebook.net", "graph.facebook.com",
        "analytics.twitter.com", "ads-twitter.com", "ads.linkedin.com", "px.ads.linkedin.com", "scorecardresearch.com",
        "quantserve.com", "hotjar.com", "mixpanel.com", "segment.io", "segment.com", "amplitude.com", "criteo.com", "criteo.net",
        "taboola.com", "outbrain.com", "adnxs.com", "rubiconproject.com", "pubmatic.com", "openx.net", "casalemedia.com",
        "yandex.ru/metrika", "mc.yandex.ru", "an.yandex.ru", "top-fwz1.mail.ru", "counter.yadro.ru", "mgid.com", "adsrvr.org",
        "moatads.com", "bluekai.com", "demdex.net", "everesttech.net", "krxd.net", "omtrdc.net", "2o7.net", "newrelic.com",
        "bat.bing.com", "clarity.ms", "tiktok.com/analytics", "analytics.tiktok.com", "ads.tiktok.com", "snap.licdn.com",
        "stats.g.doubleclick.net", "adform.net", "smartadserver.com", "advertising.com", "yieldmo.com", "sharethrough.com",
        "fullstory.com", "mouseflow.com", "crazyegg.com", "optimizely.com", "branch.io", "appsflyer.com", "adjust.com",
    )

    fun isTracker(host: String?): Boolean {
        if (host == null) return false
        val h = host.lowercase()
        var d = h
        while (true) {
            if (d in hosts) return true
            val i = d.indexOf('.')
            if (i < 0) return false
            d = d.substring(i + 1)
            if (!d.contains('.')) return false
        }
    }
}
