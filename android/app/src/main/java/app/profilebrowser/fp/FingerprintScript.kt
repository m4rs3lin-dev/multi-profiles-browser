package app.profilebrowser.fp

import app.profilebrowser.data.GeoMode
import app.profilebrowser.data.LaunchConfig
import app.profilebrowser.data.WebRtcMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class FpSpec(
    val ua: String, val major: Int, val fullVersion: String, val platform: String,
    val model: String, val platformVersion: String,
    val cores: Int, val memory: Int, val touch: Int, val langs: List<String>, val tz: String,
    val sw: Int, val sh: Int, val dpr: Double,
    val glv: String, val glr: String,
    val seed: Int, val canvasNoise: Boolean, val audioNoise: Boolean,
    val battery: Boolean, val batteryLevel: Double, val charging: Boolean,
    val blockRtc: Boolean, val geo: String, val lat: Double, val lon: Double,
)

object FingerprintScript {
    private val json = Json { encodeDefaults = true }

    fun spec(cfg: LaunchConfig, engineVersion: String): FpSpec {
        val fp = cfg.profile.fp
        val preset = DevicePresets.byId(fp.presetId)
        val major = Ua.effectiveMajor(fp, engineVersion)
        val full = if (fp.chromeMajor > 0 && fp.chromeMajor != EngineInfo.major(engineVersion)) "$major.0.0.0" else engineVersion
        val seed = (fp.seed xor (fp.seed ushr 32)).toInt()
        val rnd = java.util.Random(fp.seed)
        return FpSpec(
            ua = Ua.build(major), major = major, fullVersion = full, platform = "Linux armv81",
            model = preset.model, platformVersion = preset.platformVersion,
            cores = fp.cores, memory = fp.memoryGb, touch = preset.touchPoints,
            langs = cfg.effectiveLanguages, tz = cfg.effectiveTimezone,
            sw = preset.cssWidth, sh = preset.cssHeight, dpr = preset.dpr,
            glv = preset.glVendor, glr = preset.glRenderer,
            seed = seed, canvasNoise = fp.canvasNoise, audioNoise = fp.audioNoise,
            battery = fp.batteryApi, batteryLevel = (50 + rnd.nextInt(51)) / 100.0, charging = rnd.nextInt(3) == 0,
            blockRtc = fp.webrtc == WebRtcMode.BLOCK,
            geo = if (fp.geo == GeoMode.SPOOF && cfg.effectiveLat != null) "spoof" else "block",
            lat = cfg.effectiveLat ?: 0.0, lon = cfg.effectiveLon ?: 0.0,
        )
    }

    fun build(spec: FpSpec): String = JS.replace("__CFG__", json.encodeToString(spec))

    // Подмена на уровне JavaScript: Proxy вокруг нативных функций сохраняет вид "[native code]".
    private val JS = """
(function(){
'use strict';
var C = __CFG__;
var OrigDTF = Intl.DateTimeFormat;
function hash2(a,b){var h=(a^0x9e3779b9)+Math.imul(b|0,0x85ebca6b)|0;h^=h>>>13;h=Math.imul(h,0xc2b2ae35);h^=h>>>16;return h>>>0;}
function defGetter(proto,name,value){
  var d=Object.getOwnPropertyDescriptor(proto,name); if(!d||!d.get) return;
  var g=new Proxy(d.get,{apply:function(){return value;}});
  Object.defineProperty(proto,name,{get:g,set:d.set,configurable:true,enumerable:d.enumerable});
}
function wrap(obj,name,fn){
  if(!obj) return; var d=Object.getOwnPropertyDescriptor(obj,name); if(!d||typeof d.value!=='function') return;
  var p=new Proxy(d.value,{apply:function(t,th,a){return fn(t,th,a);}});
  Object.defineProperty(obj,name,{value:p,writable:d.writable,configurable:true,enumerable:d.enumerable});
}
function safe(f){try{f();}catch(e){}}

/* ---- Navigator ---- */
safe(function(){
  var N=Navigator.prototype;
  defGetter(N,'userAgent',C.ua);
  defGetter(N,'appVersion',C.ua.replace('Mozilla/',''));
  defGetter(N,'platform',C.platform);
  defGetter(N,'hardwareConcurrency',C.cores);
  defGetter(N,'deviceMemory',C.memory);
  defGetter(N,'maxTouchPoints',C.touch);
  defGetter(N,'language',C.langs[0]);
  defGetter(N,'languages',Object.freeze(C.langs.slice()));
  if(Object.getOwnPropertyDescriptor(N,'userAgentData')){
    var grease={brand:'Not)A;Brand',version:'99'};
    var brands=Object.freeze([Object.freeze(grease),Object.freeze({brand:'Chromium',version:String(C.major)}),Object.freeze({brand:'Google Chrome',version:String(C.major)})]);
    var fv=C.fullVersion;
    var fvl=[{brand:'Not)A;Brand',version:'99.0.0.0'},{brand:'Chromium',version:fv},{brand:'Google Chrome',version:fv}];
    var uad={
      get brands(){return brands;}, get mobile(){return true;}, get platform(){return 'Android';},
      getHighEntropyValues:function(h){
        var all={architecture:'',bitness:'',model:C.model,platformVersion:C.platformVersion,uaFullVersion:fv,fullVersionList:fvl,wow64:false,formFactors:['Mobile']};
        var r={brands:brands,mobile:true,platform:'Android'};
        (h||[]).forEach(function(k){if(k in all) r[k]=all[k];});
        return Promise.resolve(r);
      },
      toJSON:function(){return {brands:brands,mobile:true,platform:'Android'};}
    };
    if(window.NavigatorUAData) Object.setPrototypeOf(uad,NavigatorUAData.prototype);
    defGetter(N,'userAgentData',uad);
  }
});

/* ---- Screen / DPR ---- */
safe(function(){
  var S=Screen.prototype;
  defGetter(S,'width',C.sw); defGetter(S,'height',C.sh);
  defGetter(S,'availWidth',C.sw); defGetter(S,'availHeight',C.sh);
  defGetter(S,'colorDepth',24); defGetter(S,'pixelDepth',24);
  defGetter(window,'devicePixelRatio',C.dpr);
});

/* ---- Часовой пояс ---- */
safe(function(){
  var TZ=C.tz; new OrigDTF('en-US',{timeZone:TZ}); // бросит RangeError, если зона неверна
  var Proxied=new Proxy(OrigDTF,{
    construct:function(t,a,nt){var l=a[0],o=a[1];if(!o||o.timeZone===undefined){o=Object.assign({},o,{timeZone:TZ});}return Reflect.construct(t,[l,o],nt);},
    apply:function(t,th,a){var l=a[0],o=a[1];if(!o||o.timeZone===undefined){o=Object.assign({},o,{timeZone:TZ});}return Reflect.apply(t,th,[l,o]);}
  });
  Object.defineProperty(Intl,'DateTimeFormat',{value:Proxied,writable:true,configurable:true,enumerable:false});
  var dtf=new OrigDTF('en-US',{timeZone:TZ,hourCycle:'h23',year:'numeric',month:'numeric',day:'numeric',hour:'numeric',minute:'numeric',second:'numeric'});
  var getTime=Date.prototype.getTime;
  function off(ts){var p=dtf.formatToParts(new Date(ts)),o={};p.forEach(function(x){o[x.type]=x.value;});
    var u=Date.UTC(+o.year,+o.month-1,+o.day,(+o.hour)%24,+o.minute,+o.second);return Math.round((Math.floor(ts/1000)*1000-u)/60000);}
  wrap(Date.prototype,'getTimezoneOffset',function(t,th){var ts=getTime.call(th);return ts!==ts?NaN:off(ts);});
  ['FullYear','Month','Date','Day','Hours','Minutes','Seconds'].forEach(function(n){
    var u=Date.prototype['getUTC'+n];
    wrap(Date.prototype,'get'+n,function(t,th){var ts=getTime.call(th);if(ts!==ts)return NaN;return u.call(new Date(ts-off(ts)*60000));});
  });
  var D=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],M=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];
  function p2(n){return (n<10?'0':'')+n;}
  function tzName(ts){try{var ps=new OrigDTF('en-US',{timeZone:TZ,timeZoneName:'long'}).formatToParts(new Date(ts));for(var i=0;i<ps.length;i++)if(ps[i].type==='timeZoneName')return ps[i].value;}catch(e){}return TZ;}
  function parts(th){var ts=getTime.call(th);if(ts!==ts)return null;var o=off(ts),l=new Date(ts-o*60000),s=-o,sg=s>=0?'+':'-';s=Math.abs(s);
    return {date:D[l.getUTCDay()]+' '+M[l.getUTCMonth()]+' '+p2(l.getUTCDate())+' '+l.getUTCFullYear(),
      time:p2(l.getUTCHours())+':'+p2(l.getUTCMinutes())+':'+p2(l.getUTCSeconds())+' GMT'+sg+p2(Math.floor(s/60))+p2(s%60)+' ('+tzName(ts)+')'};}
  wrap(Date.prototype,'toString',function(t,th){var p=parts(th);return p?p.date+' '+p.time:'Invalid Date';});
  wrap(Date.prototype,'toDateString',function(t,th){var p=parts(th);return p?p.date:'Invalid Date';});
  wrap(Date.prototype,'toTimeString',function(t,th){var p=parts(th);return p?p.time:'Invalid Date';});
  ['toLocaleString','toLocaleDateString','toLocaleTimeString'].forEach(function(n){
    wrap(Date.prototype,n,function(t,th,a){var o=a[1];if(!o||o.timeZone===undefined)o=Object.assign({},o,{timeZone:TZ});return Reflect.apply(t,th,[a[0],o]);});
  });
});

/* ---- WebGL ---- */
safe(function(){
  function patch(proto){ if(!proto) return;
    wrap(proto,'getParameter',function(t,th,a){var p=a[0];
      if(p===37445) return C.glv; if(p===37446) return C.glr;
      if(p===7936) return 'WebKit'; if(p===7937) return 'WebKit WebGL';
      return Reflect.apply(t,th,a);});
  }
  patch(window.WebGLRenderingContext&&WebGLRenderingContext.prototype);
  patch(window.WebGL2RenderingContext&&WebGL2RenderingContext.prototype);
});

/* ---- Canvas: детерминированный шум, стабильный для профиля ---- */
if(C.canvasNoise) safe(function(){
  var gid=CanvasRenderingContext2D.prototype.getImageData;
  var is2d=new WeakSet();
  wrap(HTMLCanvasElement.prototype,'getContext',function(t,th,a){
    var r=Reflect.apply(t,th,a); if(r&&a[0]==='2d') is2d.add(th); return r;});
  function noisify(img,ox,oy){var d=img.data,w=img.width;
    for(var i=0;i<d.length;i+=4){var px=(i>>2)%w+ox,py=((i>>2)/w|0)+oy,h=hash2(C.seed,px*7919+py);
      if((h&31)===0){var ch=(h>>>8)%3;d[i+ch]=d[i+ch]^1;}}}
  wrap(CanvasRenderingContext2D.prototype,'getImageData',function(t,th,a){
    var r=Reflect.apply(t,th,a); noisify(r,a[0]|0,a[1]|0); return r;});
  function copy(cv){
    if(!is2d.has(cv)||!cv.width||!cv.height) return cv;
    var c2=document.createElement('canvas'); c2.width=cv.width; c2.height=cv.height;
    var x2=c2.getContext('2d'); var img=gid.call(cv.getContext('2d'),0,0,cv.width,cv.height);
    noisify(img,0,0); x2.putImageData(img,0,0); return c2;}
  ['toDataURL','toBlob'].forEach(function(n){
    wrap(HTMLCanvasElement.prototype,n,function(t,th,a){var c=th;try{c=copy(th);}catch(e){}return Reflect.apply(t,c,a);});
  });
});

/* ---- Audio ---- */
if(C.audioNoise) safe(function(){
  var seen=new WeakMap();
  if(window.AudioBuffer) wrap(AudioBuffer.prototype,'getChannelData',function(t,th,a){
    var d=Reflect.apply(t,th,a); var m=seen.get(th); if(!m){m={};seen.set(th,m);}
    if(!m[a[0]]){m[a[0]]=1; var step=Math.max(1,(d.length/4000)|0);
      for(var i=0;i<d.length;i+=step){d[i]+=((hash2(C.seed^0x5bd1e995,i)/4294967296)-0.5)*1e-7;}}
    return d;});
  if(window.AnalyserNode) wrap(AnalyserNode.prototype,'getFloatFrequencyData',function(t,th,a){
    Reflect.apply(t,th,a); var d=a[0]; for(var i=0;i<d.length;i+=7){d[i]+=((hash2(C.seed,i)/4294967296)-0.5)*1e-3;} });
});

/* ---- Battery ---- */
if(C.battery) safe(function(){
  if(!navigator.getBattery) return;
  var bat=new EventTarget();
  Object.defineProperties(bat,{charging:{get:function(){return C.charging;},enumerable:true},
    chargingTime:{get:function(){return C.charging?1800:Infinity;},enumerable:true},
    dischargingTime:{get:function(){return C.charging?Infinity:21600;},enumerable:true},
    level:{get:function(){return C.batteryLevel;},enumerable:true}});
  wrap(Navigator.prototype,'getBattery',function(){return Promise.resolve(bat);});
});

/* ---- Медиа-устройства ---- */
safe(function(){
  if(!window.MediaDevices) return;
  wrap(MediaDevices.prototype,'enumerateDevices',function(){return Promise.resolve([]);});
  wrap(MediaDevices.prototype,'getUserMedia',function(){return Promise.reject(new DOMException('Permission denied','NotAllowedError'));});
});

/* ---- WebRTC ---- */
if(C.blockRtc) safe(function(){
  ['RTCPeerConnection','webkitRTCPeerConnection','RTCSessionDescription','RTCIceCandidate','RTCDataChannel','RTCRtpSender','RTCRtpReceiver','RTCRtpTransceiver','RTCDtlsTransport','RTCIceTransport','RTCSctpTransport'].forEach(function(n){
    try{delete window[n];}catch(e){}
    try{if(n in window) Object.defineProperty(window,n,{value:undefined,configurable:true,writable:true});}catch(e){}
  });
  try{delete Navigator.prototype.getUserMedia;}catch(e){}
  try{delete Navigator.prototype.webkitGetUserMedia;}catch(e){}
});

/* ---- Геолокация ---- */
safe(function(){
  if(!window.Geolocation) return; var G=Geolocation.prototype;
  var denied={code:1,message:'User denied Geolocation',PERMISSION_DENIED:1,POSITION_UNAVAILABLE:2,TIMEOUT:3};
  function pos(){var j=function(s){return ((hash2(C.seed,s)/4294967296)-0.5)*0.0006;};
    return {coords:{latitude:C.lat+j(1),longitude:C.lon+j(2),accuracy:30+(hash2(C.seed,3)%40),altitude:null,altitudeAccuracy:null,heading:null,speed:null},timestamp:Date.now()};}
  var wid=0;
  wrap(G,'getCurrentPosition',function(t,th,a){setTimeout(function(){if(C.geo==='spoof'){a[0]&&a[0](pos());}else{a[1]&&a[1](denied);}},C.geo==='spoof'?150:0);});
  wrap(G,'watchPosition',function(t,th,a){var id=++wid;setTimeout(function(){if(C.geo==='spoof'){a[0]&&a[0](pos());}else{a[1]&&a[1](denied);}},150);return id;});
  wrap(G,'clearWatch',function(){});
  if(window.Permissions) wrap(Permissions.prototype,'query',function(t,th,a){
    if(a[0]&&a[0].name==='geolocation'){var st={state:C.geo==='spoof'?'granted':'denied',onchange:null};
      if(window.PermissionStatus) Object.setPrototypeOf(st,PermissionStatus.prototype);
      var o={}; Object.defineProperty(o,'state',{value:st.state,enumerable:true}); if(window.PermissionStatus) Object.setPrototypeOf(o,PermissionStatus.prototype);
      return Promise.resolve(o);}
    return Reflect.apply(t,th,a);});
});
})();
""".trimIndent()
}
