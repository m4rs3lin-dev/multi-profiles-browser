package app.profilebrowser.slot

import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.profilebrowser.R
import app.profilebrowser.fp.Level
import app.profilebrowser.net.TunnelState
import org.json.JSONObject
import java.io.ByteArrayInputStream

data class LeakRow(@StringRes val label: Int, val expected: String, val actual: String, val level: Level)

/** Открывает тестовую страницу В ТЕКУЩЕМ профиле (тот же прокси, те же подмены) и сравнивает, что видит сайт, с ожидаемым. */
class LeakCheck(private val vm: BrowserViewModel) {
    val rows = mutableStateListOf<LeakRow>()
    var running by mutableStateOf(false)
    var error by mutableStateOf("")
    private var wv: WebView? = null
    private val main = Handler(Looper.getMainLooper())

    fun run() {
        rows.clear(); error = ""; running = true
        wv?.destroy()
        val v = WebView(MutableContextWrapper(vm.app))
        vm.configureForLeak(v)
        v.addJavascriptInterface(object {
            @JavascriptInterface fun report(json: String) { main.post { finish(json) } }
        }, "PBBridge")
        v.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, r: WebResourceRequest): WebResourceResponse? =
                if (vm.tunnel.value != TunnelState.UP)
                    WebResourceResponse("text/plain", "utf-8", 503, "Proxy down", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                else null
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (!vm.docStartSupported) view.evaluateJavascript(vm.spec.let { app.profilebrowser.fp.FingerprintScript.build(it) }, null)
            }
        }
        wv = v
        v.loadDataWithBaseURL("https://pb-check.invalid/", PAGE, "text/html", "utf-8", null)
        main.postDelayed({ if (running) { running = false; error = vm.app.getString(R.string.leak_timeout) } }, 30000)
    }

    fun destroy() { wv?.destroy(); wv = null }

    private fun finish(json: String) {
        running = false
        val r = runCatching { JSONObject(json) }.getOrElse { error = it.message ?: "json"; return }
        val s = vm.spec; val cfg = vm.cfg
        rows.clear()
        fun eq(label: Int, exp: String, act: String, warn: Boolean = false) =
            rows.add(LeakRow(label, exp, act, if (exp == act) Level.OK else if (warn) Level.WARN else Level.BAD))

        eq(R.string.leak_ua, s.ua, r.optString("ua"))
        rows.add(LeakRow(R.string.leak_webview_marker, "—", if (r.optString("ua").contains("; wv)")) "wv" else "—",
            if (r.optString("ua").contains("; wv)")) Level.BAD else Level.OK))
        eq(R.string.leak_platform, s.platform, r.optString("platform"))
        eq(R.string.leak_cores, s.cores.toString(), r.optString("cores"))
        eq(R.string.leak_memory, s.memory.toString(), r.optString("mem"))
        eq(R.string.leak_touch, s.touch.toString(), r.optString("touch"))
        val langs = (0 until (r.optJSONArray("langs")?.length() ?: 0)).joinToString(",") { r.getJSONArray("langs").getString(it) }
        eq(R.string.leak_langs, s.langs.joinToString(","), langs)
        eq(R.string.leak_tz, s.tz, r.optString("tz"))
        eq(R.string.leak_screen, "${s.sw}x${s.sh}", "${r.optInt("sw")}x${r.optInt("sh")}")
        eq(R.string.leak_dpr, s.dpr.toString(), r.optDouble("dpr").toString())
        val iw = r.optInt("iw")
        rows.add(LeakRow(R.string.leak_viewport, "≈ ${s.sw}", "$iw", if (kotlin.math.abs(iw - s.sw) <= 24) Level.OK else Level.WARN))
        eq(R.string.leak_gl_vendor, s.glv, r.optString("glv"))
        eq(R.string.leak_gl_renderer, s.glr, r.optString("glr"))
        val a = r.optString("cvA"); val b = r.optString("cvB")
        rows.add(LeakRow(R.string.leak_canvas, if (s.canvasNoise) "stable" else "—", "$a / $b", if (a.isNotEmpty() && a == b) Level.OK else Level.BAD))
        eq(R.string.leak_uad, s.model + " / " + s.platformVersion, r.optString("uadModel") + " / " + r.optString("uadPv"), warn = true)

        val rtcPresent = r.optBoolean("rtc")
        val ips = (0 until (r.optJSONArray("rtcIps")?.length() ?: 0)).map { r.getJSONArray("rtcIps").getString(it) }.distinct()
        rows.add(LeakRow(R.string.leak_rtc, if (s.blockRtc) "off" else "—",
            if (!rtcPresent) "off" else "on " + ips.joinToString(","),
            if (s.blockRtc) (if (rtcPresent) Level.BAD else Level.OK) else if (ips.isEmpty()) Level.OK else Level.WARN))
        val media = r.optInt("media", -1)
        rows.add(LeakRow(R.string.leak_media, "0", media.toString(), if (media == 0) Level.OK else Level.WARN))
        val geo = r.optString("geo")
        rows.add(LeakRow(R.string.leak_geo, if (s.geo == "spoof") "${"%.2f".format(s.lat)},${"%.2f".format(s.lon)}" else "denied",
            geo, if ((s.geo == "spoof" && !geo.startsWith("denied")) || (s.geo == "block" && geo.startsWith("denied"))) Level.OK else Level.WARN))

        val ip = r.optString("ip")
        val expIp = cfg.proxyIp
        rows.add(LeakRow(R.string.leak_ip, expIp.ifEmpty { "—" }, ip.ifEmpty { r.optString("ipErr", "?") },
            when { ip.isEmpty() -> Level.BAD; expIp.isEmpty() -> Level.INFO; ip == expIp -> Level.OK; else -> Level.WARN }))
        val ipTz = r.optString("ipTz")
        rows.add(LeakRow(R.string.leak_ip_tz, s.tz, ipTz.ifEmpty { "?" }, if (ipTz.isEmpty()) Level.INFO else if (ipTz == s.tz) Level.OK else Level.BAD))
        val xrw = r.optString("xrw")
        rows.add(LeakRow(R.string.leak_xrw, "—", xrw.ifEmpty { "—" }, if (xrw.isEmpty()) Level.OK else Level.BAD))
        val al = r.optString("al")
        rows.add(LeakRow(R.string.leak_accept_lang, s.langs.firstOrNull() ?: "", al.ifEmpty { "?" },
            if (al.startsWith(s.langs.firstOrNull() ?: "§§")) Level.OK else Level.WARN))
        rows.add(LeakRow(R.string.leak_ch_header, "Sec-CH-UA", r.optString("ch").ifEmpty { "—" }, if (r.optString("ch").isEmpty()) Level.WARN else Level.OK))
        val dns = vm.proxy?.localDnsLookups?.get() ?: 0
        rows.add(LeakRow(R.string.leak_dns, if (vm.isDirect) "—" else "0", dns.toString(), if (vm.isDirect) Level.INFO else if (dns == 0) Level.OK else Level.BAD))
        wv?.destroy(); wv = null
    }

    companion object {
        private val PAGE = """
<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"></head><body>
<script>
(async function(){
  var R={};
  function h(s){var x=0;for(var i=0;i<s.length;i++){x=(Math.imul(31,x)+s.charCodeAt(i))|0;}return (x>>>0).toString(16);}
  R.ua=navigator.userAgent; R.platform=navigator.platform; R.cores=navigator.hardwareConcurrency; R.mem=navigator.deviceMemory; R.touch=navigator.maxTouchPoints;
  R.langs=Array.from(navigator.languages||[]); R.tz=Intl.DateTimeFormat().resolvedOptions().timeZone; R.tzOff=new Date().getTimezoneOffset();
  R.sw=screen.width; R.sh=screen.height; R.dpr=window.devicePixelRatio; R.iw=window.innerWidth; R.ih=window.innerHeight;
  R.wd=navigator.webdriver; R.chromeObj=!!window.chrome;
  try{var c=document.createElement('canvas');var g=c.getContext('webgl');var e=g.getExtension('WEBGL_debug_renderer_info');R.glv=g.getParameter(e.UNMASKED_VENDOR_WEBGL);R.glr=g.getParameter(e.UNMASKED_RENDERER_WEBGL);}catch(e){R.glv='';R.glr='';}
  function cv(){var c=document.createElement('canvas');c.width=220;c.height=60;var x=c.getContext('2d');x.textBaseline='top';x.font='16px Arial';x.fillStyle='#f60';x.fillRect(10,5,100,30);x.fillStyle='#069';x.fillText('ProfileCheck 123',4,15);return c.toDataURL();}
  try{R.cvA=h(cv());R.cvB=h(cv());}catch(e){R.cvA='';R.cvB='x';}
  try{if(navigator.userAgentData){var d=await navigator.userAgentData.getHighEntropyValues(['model','platformVersion']);R.uadModel=d.model;R.uadPv=d.platformVersion;}}catch(e){}
  R.battery=(typeof navigator.getBattery==='function');
  try{R.media=(await navigator.mediaDevices.enumerateDevices()).length;}catch(e){R.media=-1;}
  R.rtc=(typeof RTCPeerConnection!=='undefined')||(typeof webkitRTCPeerConnection!=='undefined'); R.rtcIps=[];
  if(R.rtc){await new Promise(function(res){try{
    var pc=new (window.RTCPeerConnection||window.webkitRTCPeerConnection)({iceServers:[{urls:'stun:stun.l.google.com:19302'}]});
    pc.createDataChannel('x');
    pc.onicecandidate=function(ev){if(!ev.candidate){res();return;}var p=(ev.candidate.candidate||'').split(' ')[4]||'';if(p)R.rtcIps.push(p);};
    pc.createOffer().then(function(o){return pc.setLocalDescription(o);});
    setTimeout(res,4000);}catch(e){res();}});}
  R.geo=await new Promise(function(res){
    if(!navigator.geolocation){res('none');return;}
    navigator.geolocation.getCurrentPosition(function(p){res(p.coords.latitude.toFixed(2)+','+p.coords.longitude.toFixed(2));},function(e){res('denied:'+e.code);},{timeout:3000});
    setTimeout(function(){res('timeout');},3500);});
  try{var r=await fetch('https://ipwho.is/');var j=await r.json();R.ip=j.ip;R.ipCountry=j.country_code;R.ipTz=j.timezone&&j.timezone.id;}catch(e){R.ip='';R.ipErr=String(e);}
  try{var r2=await fetch('https://httpbin.org/headers');var hd=(await r2.json()).headers;R.xrw=hd['X-Requested-With']||'';R.al=hd['Accept-Language']||'';R.ch=hd['Sec-Ch-Ua']||'';}catch(e){R.al='';}
  PBBridge.report(JSON.stringify(R));
})();
</script></body></html>
""".trimIndent()
    }
}
