package app.profilebrowser.fp

import android.content.Context
import androidx.webkit.WebViewCompat
import app.profilebrowser.data.FingerprintConfig

/**
 * Каталог «железа». Пользователь выбирает пресет целиком: ОС → GPU → ядра → память → экран
 * взаимосвязаны. Отдельные несвязанные значения выбрать нельзя; память — только из допустимых для модели.
 * Значения — правдоподобные для данной модели; перед использованием сверяйте с реальным устройством.
 */
data class DevicePreset(
    val id: String,
    val brand: String,
    val model: String,           // для Client Hints (model)
    val title: String,
    val androidVersion: String,  // "14"
    val platformVersion: String, // "14.0.0" для Sec-CH-UA-Platform-Version
    val soc: String,
    val cores: Int,
    val memoryOptions: List<Int>,
    val defaultMemory: Int,
    val cssWidth: Int,
    val cssHeight: Int,
    val dpr: Double,
    val touchPoints: Int,
    val glVendor: String,        // UNMASKED_VENDOR_WEBGL
    val glRenderer: String,      // UNMASKED_RENDERER_WEBGL
    val gpu: String,
)

object DevicePresets {
    val all = listOf(
        DevicePreset("pixel8", "Google", "Pixel 8", "Google Pixel 8", "14", "14.0.0", "Google Tensor G3", 8, listOf(8), 8, 412, 915, 2.625, 5, "ARM", "Mali-G715-Immortalis MC10", "Mali-G715"),
        DevicePreset("pixel7", "Google", "Pixel 7", "Google Pixel 7", "14", "14.0.0", "Google Tensor G2", 8, listOf(8), 8, 412, 915, 2.625, 5, "ARM", "Mali-G710", "Mali-G710"),
        DevicePreset("pixel6", "Google", "Pixel 6", "Google Pixel 6", "13", "13.0.0", "Google Tensor", 8, listOf(8), 8, 412, 915, 2.625, 5, "ARM", "Mali-G78", "Mali-G78"),
        DevicePreset("s23", "Samsung", "SM-S911B", "Samsung Galaxy S23", "14", "14.0.0", "Snapdragon 8 Gen 2", 8, listOf(8), 8, 360, 780, 3.0, 5, "Qualcomm", "Adreno (TM) 740", "Adreno 740"),
        DevicePreset("s24", "Samsung", "SM-S921U", "Samsung Galaxy S24 (US)", "14", "14.0.0", "Snapdragon 8 Gen 3", 8, listOf(8), 8, 360, 780, 3.0, 5, "Qualcomm", "Adreno (TM) 750", "Adreno 750"),
        DevicePreset("a54", "Samsung", "SM-A546B", "Samsung Galaxy A54", "14", "14.0.0", "Exynos 1380", 8, listOf(4, 8), 4, 360, 780, 3.0, 5, "ARM", "Mali-G68", "Mali-G68"),
        DevicePreset("mi13", "Xiaomi", "2211133G", "Xiaomi 13", "14", "14.0.0", "Snapdragon 8 Gen 2", 8, listOf(8), 8, 393, 873, 2.75, 5, "Qualcomm", "Adreno (TM) 740", "Adreno 740"),
        DevicePreset("note12", "Xiaomi", "23021RAAEG", "Redmi Note 12", "13", "13.0.0", "Snapdragon 685", 8, listOf(4, 8), 4, 393, 873, 2.75, 5, "Qualcomm", "Adreno (TM) 610", "Adreno 610"),
        DevicePreset("op11", "OnePlus", "CPH2449", "OnePlus 11", "14", "14.0.0", "Snapdragon 8 Gen 2", 8, listOf(8), 8, 412, 919, 3.5, 5, "Qualcomm", "Adreno (TM) 740", "Adreno 740"),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()
}

object EngineInfo {
    const val FALLBACK = "131.0.6778.39"

    /** Версия установленного системного WebView (его движок реально и исполняет страницы). */
    fun version(ctx: Context): String =
        runCatching { WebViewCompat.getCurrentWebViewPackage(ctx)?.versionName }.getOrNull()
            ?.takeIf { it.matches(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+.*")) }?.substringBefore(' ') ?: FALLBACK

    fun packageName(ctx: Context): String =
        runCatching { WebViewCompat.getCurrentWebViewPackage(ctx)?.packageName }.getOrNull() ?: "?"

    fun major(version: String) = version.substringBefore('.').toIntOrNull() ?: 131
}

object Ua {
    /**
     * Как у настоящего Chrome на Android с UA Reduction: «Android 10; K», версия «M.0.0.0».
     * Реальная модель/версия ОС отдаются только через Client Hints (navigator.userAgentData).
     * Маркера "; wv)" нет.
     */
    fun build(major: Int) =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Mobile Safari/537.36"

    fun effectiveMajor(fp: FingerprintConfig, engineVersion: String) =
        if (fp.chromeMajor > 0) fp.chromeMajor else EngineInfo.major(engineVersion)
}

object Locales {
    private val map = mapOf(
        "US" to listOf("en-US", "en"), "GB" to listOf("en-GB", "en"), "CA" to listOf("en-CA", "en", "fr-CA"),
        "AU" to listOf("en-AU", "en"), "DE" to listOf("de-DE", "de", "en-US", "en"), "AT" to listOf("de-AT", "de", "en"),
        "CH" to listOf("de-CH", "de", "en"), "FR" to listOf("fr-FR", "fr", "en-US", "en"), "ES" to listOf("es-ES", "es", "en"),
        "IT" to listOf("it-IT", "it", "en"), "NL" to listOf("nl-NL", "nl", "en"), "PL" to listOf("pl-PL", "pl", "en"),
        "PT" to listOf("pt-PT", "pt", "en"), "BR" to listOf("pt-BR", "pt", "en"), "RU" to listOf("ru-RU", "ru", "en-US", "en"),
        "UA" to listOf("uk-UA", "uk", "ru", "en"), "KZ" to listOf("ru-KZ", "ru", "kk", "en"), "TR" to listOf("tr-TR", "tr", "en"),
        "JP" to listOf("ja-JP", "ja", "en"), "KR" to listOf("ko-KR", "ko", "en"), "IN" to listOf("en-IN", "en", "hi"),
        "MX" to listOf("es-MX", "es", "en"), "SE" to listOf("sv-SE", "sv", "en"), "FI" to listOf("fi-FI", "fi", "en"),
        "CZ" to listOf("cs-CZ", "cs", "en"), "RO" to listOf("ro-RO", "ro", "en"), "TH" to listOf("th-TH", "th", "en"),
        "ID" to listOf("id-ID", "id", "en"), "SG" to listOf("en-SG", "en", "zh"), "AE" to listOf("ar-AE", "ar", "en"),
    )

    fun languagesFor(cc: String): List<String> = map[cc.uppercase()] ?: listOf("en-US", "en")
}
