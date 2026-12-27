package app.profilebrowser.data

import android.content.Context
import android.content.Intent
import app.profilebrowser.fp.DevicePresets
import app.profilebrowser.fp.Locales
import app.profilebrowser.slot.SlotControl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID
import kotlin.random.Random

/**
 * Единственный «писатель» профилей, прокси, секретов и настроек. Живёт ТОЛЬКО в главном процессе.
 * Слот-процессы получают конфигурацию через [ConfigProvider].
 */
class Repo private constructor(private val ctx: Context) {
    private val lock = Any()
    private val dir = File(ctx.filesDir, "store").apply { mkdirs() }
    val secrets: SecretStore by lazy { SecretStore(ctx) }

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()
    private val _proxies = MutableStateFlow<List<ProxyEntry>>(emptyList())
    val proxies: StateFlow<List<ProxyEntry>> = _proxies.asStateFlow()
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    private val _runtime = MutableStateFlow<Map<String, RuntimeStatus>>(emptyMap())
    val runtime: StateFlow<Map<String, RuntimeStatus>> = _runtime.asStateFlow()

    init {
        _profiles.value = read("profiles.json", ListSerializer(Profile.serializer())) ?: emptyList()
        _proxies.value = read("proxies.json", ListSerializer(ProxyEntry.serializer())) ?: emptyList()
        _settings.value = read("settings.json", AppSettings.serializer()) ?: AppSettings()
    }

    // ---------- файлы ----------
    private fun <T> read(name: String, s: kotlinx.serialization.KSerializer<T>): T? = try {
        val f = File(dir, name)
        if (f.exists()) AppJson.decodeFromString(s, f.readText()) else null
    } catch (e: Exception) { null }

    private fun write(name: String, text: String) {
        val tmp = File(dir, "$name.tmp"); tmp.writeText(text)
        if (!tmp.renameTo(File(dir, name))) { File(dir, name).writeText(text); tmp.delete() }
    }

    private fun saveProfiles() = write("profiles.json", AppJson.encodeToString(ListSerializer(Profile.serializer()), _profiles.value))
    private fun saveProxies() = write("proxies.json", AppJson.encodeToString(ListSerializer(ProxyEntry.serializer()), _proxies.value))

    fun profileDataDir(id: String): File = File(ctx.filesDir, "pdata/$id").apply { mkdirs() }

    // ---------- профили ----------
    fun freeSlot(): Int? {
        val used = _profiles.value.map { it.slot }.toSet()
        return (0 until MAX_PROFILES).firstOrNull { it !in used }
    }

    fun newProfileDraft(name: String): Profile? {
        val slot = freeSlot() ?: return null
        val preset = DevicePresets.all.first()
        return Profile(
            id = UUID.randomUUID().toString().replace("-", ""),
            name = name, slot = slot, createdAt = System.currentTimeMillis(),
            fp = FingerprintConfig(
                presetId = preset.id, seed = Random.nextLong(1, Int.MAX_VALUE.toLong()),
                memoryGb = preset.defaultMemory, cores = preset.cores,
            ),
        )
    }

    fun saveProfile(p: Profile) = synchronized(lock) {
        val list = _profiles.value.toMutableList()
        val i = list.indexOfFirst { it.id == p.id }
        if (i >= 0) list[i] = p else list.add(p)
        _profiles.value = list; saveProfiles()
    }

    fun getProfile(id: String): Profile? = _profiles.value.firstOrNull { it.id == id }

    fun duplicate(id: String): Profile? = synchronized(lock) {
        val src = getProfile(id) ?: return null
        val slot = freeSlot() ?: return null
        val copy = src.copy(
            id = UUID.randomUUID().toString().replace("-", ""), name = src.name + " (копия)", slot = slot,
            generation = 0, createdAt = System.currentTimeMillis(), lastActiveAt = 0,
            fp = src.fp.copy(seed = Random.nextLong(1, Int.MAX_VALUE.toLong())),
        )
        saveProfile(copy); copy
    }

    fun deleteProfile(id: String) {
        val p = getProfile(id) ?: return
        SlotControl.kill(ctx, p.slot)
        synchronized(lock) { _profiles.value = _profiles.value.filter { it.id != id }; saveProfiles() }
        File(ctx.filesDir, "pdata/$id").deleteRecursively()
        scheduleCleanup()
    }

    /** Реальная очистка: новое поколение = новый пустой каталог WebView, старый удаляется после остановки процесса. */
    fun wipe(id: String) {
        val p = getProfile(id) ?: return
        SlotControl.kill(ctx, p.slot)
        saveProfile(p.copy(generation = p.generation + 1))
        val d = profileDataDir(id)
        listOf("history.json", "downloads.json", "cookie_import.json", "cookie_export.json").forEach { File(d, it).delete() }
        File(ctx.getExternalFilesDir(null), "dl_${id.take(8)}").deleteRecursively()
        scheduleCleanup()
    }

    fun touch(id: String) {
        getProfile(id)?.let { saveProfile(it.copy(lastActiveAt = System.currentTimeMillis())) }
    }

    fun reportStatus(id: String, state: String) {
        _runtime.value = _runtime.value + (id to RuntimeStatus(state, System.currentTimeMillis()))
    }

    // ---------- прокси ----------
    fun saveProxy(p: ProxyEntry, login: String? = null, password: String? = null) = synchronized(lock) {
        val list = _proxies.value.toMutableList()
        val hasAuth = if (login != null) login.isNotEmpty() else p.hasAuth
        val e = p.copy(hasAuth = hasAuth)
        val i = list.indexOfFirst { it.id == e.id }
        if (i >= 0) list[i] = e else list.add(e)
        _proxies.value = list; saveProxies()
        if (login != null) secrets.put(e.id, login, password ?: "")
    }

    fun getProxy(id: String?): ProxyEntry? = id?.let { i -> _proxies.value.firstOrNull { it.id == i } }

    fun deleteProxy(id: String) = synchronized(lock) {
        _proxies.value = _proxies.value.filter { it.id != id }; saveProxies(); secrets.remove(id)
        _profiles.value = _profiles.value.map { if (it.proxyId == id) it.copy(proxyId = null) else it }; saveProfiles()
    }

    fun setCheck(id: String, c: ProxyCheck) = synchronized(lock) {
        _proxies.value = _proxies.value.map { if (it.id == id) it.copy(check = c) else it }; saveProxies()
    }

    fun profilesUsingProxy(proxyId: String) = _profiles.value.filter { it.proxyId == proxyId }

    // ---------- настройки ----------
    fun saveSettings(s: AppSettings) { _settings.value = s; write("settings.json", AppJson.encodeToString(AppSettings.serializer(), s)) }

    // ---------- запуск ----------
    fun buildLaunchConfig(id: String): LaunchConfig? {
        val p = getProfile(id) ?: return null
        val proxy = getProxy(p.proxyId)
        val chk = proxy?.check?.takeIf { it.ok }
        var tz = p.fp.timezone; var langs = p.fp.languages
        var lat: Double? = null; var lon: Double? = null
        if (p.fp.autoLocale && chk != null) {
            if (chk.timezone.isNotEmpty()) tz = chk.timezone
            if (chk.countryCode.isNotEmpty()) langs = Locales.languagesFor(chk.countryCode)
        }
        if (p.fp.geo == GeoMode.SPOOF) {
            if (p.fp.geoFromProxy && chk?.lat != null && chk.lon != null) { lat = chk.lat; lon = chk.lon }
            else { lat = p.fp.geoLat; lon = p.fp.geoLon }
        }
        return LaunchConfig(
            profile = p, proxy = proxy,
            login = proxy?.let { secrets.login(it.id) } ?: "", password = proxy?.let { secrets.password(it.id) } ?: "",
            settings = _settings.value, effectiveTimezone = tz, effectiveLanguages = langs,
            effectiveLat = lat, effectiveLon = lon, proxyIp = chk?.ip ?: "", proxyCountry = chk?.countryCode ?: "",
        )
    }

    // ---------- очистка осиротевших каталогов WebView ----------
    private val token = Regex("pf[0-9a-f]{8}g\\d+")

    fun scheduleCleanup() {
        Thread {
            repeat(3) {
                Thread.sleep(1500)
                cleanOrphans()
            }
        }.start()
    }

    fun cleanOrphans() {
        val live = _profiles.value.map { it.dataSuffix() }.toSet()
        val roots = listOfNotNull(ctx.dataDir, ctx.cacheDir, ctx.codeCacheDir)
        for (root in roots) {
            root.listFiles()?.forEach { f ->
                if (!f.name.contains("webview", ignoreCase = true)) return@forEach
                val t = token.find(f.name)?.value ?: return@forEach
                if (t !in live) f.deleteRecursively()
            }
        }
    }

    companion object {
        @Volatile private var inst: Repo? = null
        fun get(ctx: Context): Repo = inst ?: synchronized(this) { inst ?: Repo(ctx.applicationContext).also { inst = it } }
    }
}
