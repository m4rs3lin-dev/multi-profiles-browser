package app.profilebrowser.net

import app.profilebrowser.data.ProxyCheck
import app.profilebrowser.data.ProxyType
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class ParsedProxy(val type: ProxyType, val host: String, val port: Int, val login: String, val password: String)

object ProxyParser {
    /** Форматы: scheme://user:pass@host:port, host:port:login:password, host:port, user:pass@host:port. */
    fun parse(raw: String, defaultType: ProxyType = ProxyType.HTTP): ParsedProxy? {
        val s = raw.trim()
        if (s.isEmpty() || s.startsWith("#")) return null
        if (s.equals("direct", true)) return ParsedProxy(ProxyType.DIRECT, "", 0, "", "")
        if ("://" in s) {
            val uri = try { URI(s) } catch (e: Exception) { return null }
            val type = when (uri.scheme.lowercase()) {
                "http" -> ProxyType.HTTP; "https" -> ProxyType.HTTPS
                "socks5", "socks5h", "socks" -> ProxyType.SOCKS5
                else -> return null
            }
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else return null
            val ui = uri.rawUserInfo?.split(":", limit = 2)
            val dec = { x: String -> java.net.URLDecoder.decode(x, "UTF-8") }
            return ParsedProxy(type, host, port, ui?.getOrNull(0)?.let(dec) ?: "", ui?.getOrNull(1)?.let(dec) ?: "")
        }
        if ("@" in s) {
            val (cred, hp) = s.split("@", limit = 2)
            val h = hp.split(":"); val c = cred.split(":", limit = 2)
            val port = h.getOrNull(1)?.toIntOrNull() ?: return null
            return ParsedProxy(defaultType, h[0], port, c[0], c.getOrNull(1) ?: "")
        }
        val p = s.split(":", limit = 4)
        val port = p.getOrNull(1)?.toIntOrNull() ?: return null
        if (port !in 1..65535 || p[0].isBlank()) return null
        return when (p.size) {
            2 -> ParsedProxy(defaultType, p[0], port, "", "")
            4 -> ParsedProxy(defaultType, p[0], port, p[2], p[3])
            else -> null
        }
    }
}

data class HttpResult(val code: Int, val body: String, val ms: Long)

/** Минимальный HTTP(S)-клиент, который ходит строго через [Upstream] (а не через системную сеть). */
object TunnelHttp {
    fun get(url: String, cfg: UpstreamConfig, timeoutMs: Int = 15000): HttpResult {
        val t0 = System.currentTimeMillis()
        val u = URI(url)
        val https = u.scheme == "https"
        val host = u.host; val port = if (u.port > 0) u.port else if (https) 443 else 80
        var sock = Upstream.connect(cfg, host, port, timeoutMs)
        try {
            sock.soTimeout = timeoutMs
            if (https) {
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(sock, host, port, true) as SSLSocket
                ssl.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) throw IOException("Сертификат не соответствует $host")
                sock = ssl
            }
            val path = (u.rawPath.takeUnless { it.isNullOrEmpty() } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
            val req = "GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Mozilla/5.0\r\nAccept: application/json\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n"
            sock.getOutputStream().apply { write(req.toByteArray()); flush() }
            val inp = java.io.BufferedInputStream(sock.getInputStream())
            val head = Upstream.readHead(inp)
            val code = head.lineSequence().first().split(" ").getOrNull(1)?.toIntOrNull() ?: 0
            val hdr = head.lines().drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
            val out = ByteArrayOutputStream()
            if (hdr["transfer-encoding"]?.contains("chunked") == true) {
                while (true) {
                    val line = readLine(inp).trim().substringBefore(';')
                    val n = line.toIntOrNull(16) ?: break
                    if (n == 0) break
                    out.write(Upstream.readN(inp, n)); readLine(inp)
                }
            } else {
                val len = hdr["content-length"]?.toIntOrNull()
                if (len != null) out.write(Upstream.readN(inp, len))
                else { val b = ByteArray(8192); while (true) { val r = inp.read(b); if (r < 0) break; out.write(b, 0, r) } }
            }
            return HttpResult(code, out.toString("UTF-8"), System.currentTimeMillis() - t0)
        } finally { runCatching { sock.close() } }
    }

    private fun readLine(i: java.io.InputStream): String {
        val sb = StringBuilder()
        while (true) { val c = i.read(); if (c < 0 || c == '\n'.code) break; sb.append(c.toChar()) }
        return sb.toString()
    }
}

object ProxyChecker {
    /** Реальный запрос через туннель к сервису определения IP. Системный стек не используется. */
    fun check(cfg: UpstreamConfig): ProxyCheck {
        val now = System.currentTimeMillis()
        var err = ""
        try {
            val r = TunnelHttp.get("https://ipwho.is/", cfg)
            val j = JSONObject(r.body)
            if (j.optBoolean("success", true) && j.has("ip")) {
                val conn = j.optJSONObject("connection")
                return ProxyCheck(
                    ok = true, ip = j.optString("ip"), country = j.optString("country"), countryCode = j.optString("country_code"),
                    city = j.optString("city"), isp = conn?.optString("isp").orEmpty().ifEmpty { conn?.optString("org").orEmpty() },
                    timezone = j.optJSONObject("timezone")?.optString("id").orEmpty(),
                    lat = if (j.has("latitude")) j.optDouble("latitude") else null,
                    lon = if (j.has("longitude")) j.optDouble("longitude") else null,
                    latencyMs = r.ms, at = now,
                )
            }
            err = j.optString("message", "ipwho.is: ошибка")
        } catch (e: ProxyFailure) { return ProxyCheck(false, at = now, error = e.message ?: "proxy") }
        catch (e: Exception) { err = e.message ?: e.javaClass.simpleName }
        // запасной сервис
        try {
            val r = TunnelHttp.get("https://ipapi.co/json/", cfg)
            val j = JSONObject(r.body)
            if (j.has("ip") && !j.has("error")) {
                return ProxyCheck(
                    ok = true, ip = j.optString("ip"), country = j.optString("country_name"), countryCode = j.optString("country_code"),
                    city = j.optString("city"), isp = j.optString("org"), timezone = j.optString("timezone"),
                    lat = if (j.has("latitude")) j.optDouble("latitude") else null,
                    lon = if (j.has("longitude")) j.optDouble("longitude") else null, latencyMs = r.ms, at = now,
                )
            }
        } catch (e: Exception) { err = err + " / " + (e.message ?: "") }
        return ProxyCheck(false, at = now, error = err.take(200))
    }
}
