package app.profilebrowser.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }

const val MAX_PROFILES = 10   // = число слотов-процессов в манифесте

@Serializable
enum class ProxyType { DIRECT, HTTP, HTTPS, SOCKS5 }

@Serializable
enum class WebRtcMode { BLOCK, ALLOW }

@Serializable
enum class GeoMode { BLOCK, SPOOF }

/** Результат реальной проверки через туннель. */
@Serializable
data class ProxyCheck(
    val ok: Boolean,
    val ip: String = "",
    val country: String = "",
    val countryCode: String = "",
    val city: String = "",
    val isp: String = "",
    val timezone: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    val latencyMs: Long = 0,
    val at: Long = 0,
    val error: String = "",
)

/** Логин/пароль НЕ хранятся здесь — только в EncryptedSharedPreferences (SecretStore). */
@Serializable
data class ProxyEntry(
    val id: String,
    val name: String,
    val type: ProxyType,
    val host: String = "",
    val port: Int = 0,
    val hasAuth: Boolean = false,
    val check: ProxyCheck? = null,
) {
    fun label(): String = if (type == ProxyType.DIRECT) "DIRECT" else "${type.name.lowercase()}://$host:$port"
}

@Serializable
data class FingerprintConfig(
    val presetId: String,
    val seed: Long,
    val memoryGb: Int,
    val cores: Int,
    /** 0 = совпадать с версией установленного WebView (рекомендуется). */
    val chromeMajor: Int = 0,
    val canvasNoise: Boolean = true,
    val audioNoise: Boolean = true,
    val batteryApi: Boolean = true,
    val webrtc: WebRtcMode = WebRtcMode.BLOCK,
    val geo: GeoMode = GeoMode.BLOCK,
    val geoFromProxy: Boolean = true,
    val geoLat: Double = 0.0,
    val geoLon: Double = 0.0,
    val autoLocale: Boolean = true,
    val timezone: String = "Europe/Berlin",
    val languages: List<String> = listOf("en-US", "en"),
)

@Serializable
data class NetworkConfig(
    val blockThirdPartyCookies: Boolean = true,
    val blockTrackers: Boolean = true,
    val disableAutofill: Boolean = true,
)

@Serializable
data class Profile(
    val id: String,
    val name: String,
    val slot: Int,
    /** При wipe увеличивается → новый каталог данных WebView, старый удаляется. */
    val generation: Int = 0,
    val tags: List<String> = emptyList(),
    val notes: String = "",
    val createdAt: Long = 0,
    val lastActiveAt: Long = 0,
    val proxyId: String? = null,
    val homepage: String = "https://duckduckgo.com/",
    val fp: FingerprintConfig,
    val net: NetworkConfig = NetworkConfig(),
) {
    /** Суффикс каталога данных WebView — уникален для (профиль, поколение). */
    fun dataSuffix(): String = "pf${id.take(8)}g$generation"
}

@Serializable
data class AppSettings(
    val theme: String = "system", // system | light | dark
    val searchEngine: String = "ddg",
)

/** Всё, что нужно слот-процессу для запуска профиля. Собирается в главном процессе. */
@Serializable
data class LaunchConfig(
    val profile: Profile,
    val proxy: ProxyEntry? = null,
    val login: String = "",
    val password: String = "",
    val settings: AppSettings = AppSettings(),
    val effectiveTimezone: String,
    val effectiveLanguages: List<String>,
    val effectiveLat: Double?,
    val effectiveLon: Double?,
    val proxyIp: String = "",
    val proxyCountry: String = "",
)

@Serializable
data class HistoryItem(val url: String, val title: String, val at: Long)

@Serializable
data class Bookmark(val url: String, val title: String, val at: Long)

@Serializable
data class RuntimeStatus(val state: String, val at: Long)

/** Содержимое зашифрованного файла бэкапа. */
@Serializable
data class BackupPayload(
    val version: Int = 1,
    val profile: Profile,
    val proxy: ProxyEntry? = null,
    val login: String = "",
    val password: String = "",
    val cookies: Map<String, String>? = null,   // origin -> "a=b; c=d"
    val bookmarks: List<Bookmark> = emptyList(),
)
