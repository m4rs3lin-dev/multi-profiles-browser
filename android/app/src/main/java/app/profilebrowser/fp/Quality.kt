package app.profilebrowser.fp

import androidx.annotation.StringRes
import app.profilebrowser.R
import app.profilebrowser.data.GeoMode
import app.profilebrowser.data.LaunchConfig
import app.profilebrowser.data.ProxyType
import app.profilebrowser.data.WebRtcMode

enum class Level { OK, INFO, WARN, BAD }

data class Finding(val level: Level, @StringRes val title: Int, @StringRes val detail: Int, val args: List<String> = emptyList())

object Quality {
    /** Проверка внутренней согласованности пресета (запрещённые комбинации). Пустой список = всё согласовано. */
    fun validate(cfg: app.profilebrowser.data.FingerprintConfig): List<String> {
        val p = DevicePresets.byId(cfg.presetId); val out = mutableListOf<String>()
        if (cfg.memoryGb !in p.memoryOptions) out += "memory"
        if (cfg.cores != p.cores) out += "cores"
        return out
    }

    /** Отчёт о качестве маскировки по настройкам профиля (до запуска). Реальные значения — на экране «Проверка утечек». */
    fun report(cfg: LaunchConfig, engineVersion: String, docStart: Boolean?, requestedWith: Boolean?): List<Finding> {
        val f = mutableListOf<Finding>()
        val fp = cfg.profile.fp
        val preset = DevicePresets.byId(fp.presetId)
        val engMajor = EngineInfo.major(engineVersion)
        val major = Ua.effectiveMajor(fp, engineVersion)

        if (validate(fp).isEmpty()) f += Finding(Level.OK, R.string.q_consistent, R.string.q_consistent_d, listOf(preset.title))
        else f += Finding(Level.BAD, R.string.q_inconsistent, R.string.q_inconsistent_d)

        f += Finding(Level.OK, R.string.q_ua_nowv, R.string.q_ua_nowv_d)
        f += Finding(Level.WARN, R.string.q_ch, R.string.q_ch_d)
        if (major != engMajor) f += Finding(Level.WARN, R.string.q_engine_mismatch, R.string.q_engine_mismatch_d, listOf(major.toString(), engMajor.toString()))
        else f += Finding(Level.OK, R.string.q_engine_match, R.string.q_engine_match_d, listOf(engMajor.toString()))
        if (docStart == false) f += Finding(Level.BAD, R.string.q_nodocstart, R.string.q_nodocstart_d)
        if (requestedWith == false) f += Finding(Level.WARN, R.string.q_xrw, R.string.q_xrw_d)

        if (cfg.proxy == null || cfg.proxy.type == ProxyType.DIRECT) f += Finding(Level.WARN, R.string.q_direct, R.string.q_direct_d)
        else if (cfg.proxy.check?.ok != true) f += Finding(Level.WARN, R.string.q_unchecked, R.string.q_unchecked_d)
        else f += Finding(Level.OK, R.string.q_geo_match, R.string.q_geo_match_d, listOf(cfg.proxyCountry, cfg.effectiveTimezone))
        if (!fp.autoLocale && cfg.proxy?.check?.ok == true && cfg.proxy.check.timezone.isNotEmpty() && cfg.proxy.check.timezone != fp.timezone)
            f += Finding(Level.BAD, R.string.q_tz_mismatch, R.string.q_tz_mismatch_d, listOf(fp.timezone, cfg.proxy.check.timezone))

        f += Finding(if (fp.webrtc == WebRtcMode.BLOCK) Level.INFO else Level.BAD,
            if (fp.webrtc == WebRtcMode.BLOCK) R.string.q_rtc_block else R.string.q_rtc_allow,
            if (fp.webrtc == WebRtcMode.BLOCK) R.string.q_rtc_block_d else R.string.q_rtc_allow_d)
        f += Finding(Level.INFO, R.string.q_media, R.string.q_media_d)
        if (fp.canvasNoise || fp.audioNoise) f += Finding(Level.INFO, R.string.q_noise, R.string.q_noise_d)
        f += Finding(Level.WARN, R.string.q_viewport, R.string.q_viewport_d)
        f += Finding(Level.WARN, R.string.q_tls, R.string.q_tls_d)
        if (fp.geo == GeoMode.SPOOF) f += Finding(Level.INFO, R.string.q_geo_spoof, R.string.q_geo_spoof_d)
        return f
    }
}
