package app.profilebrowser.net

import app.profilebrowser.data.ProxyType
import java.io.IOException
import java.io.InputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class UpstreamConfig(
    val type: ProxyType,
    val host: String,
    val port: Int,
    val login: String = "",
    val password: String = "",
) {
    val isDirect get() = type == ProxyType.DIRECT
}

/** Сбой самого прокси (недоступен / отказ авторизации) — в отличие от ошибки целевого сайта. */
class ProxyFailure(message: String, val auth: Boolean = false) : IOException(message)

/** Ошибка целевого узла за прокси (не повод включать kill switch). */
class TargetFailure(message: String) : IOException(message)

object Upstream {
    private val ipv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /** Открыть туннель до host:port через upstream. DNS для SOCKS5/HTTP-CONNECT резолвит сам прокси (socks5h). */
    fun connect(cfg: UpstreamConfig, host: String, port: Int, timeoutMs: Int = 15000, onLocalDns: (() -> Unit)? = null): Socket {
        if (cfg.isDirect) {
            onLocalDns?.invoke()
            val s = Socket()
            s.connect(InetSocketAddress(host, port), timeoutMs)
            return s
        }
        val s = openToProxy(cfg, timeoutMs)
        try {
            s.soTimeout = timeoutMs
            when (cfg.type) {
                ProxyType.SOCKS5 -> socks5(s, cfg, host, port)
                else -> httpConnect(s, cfg, host, port)
            }
            s.soTimeout = 0
            return s
        } catch (e: Exception) {
            runCatching { s.close() }
            throw e
        }
    }

    /** Сокет до самого прокси (для HTTPS-прокси — с TLS). */
    fun openToProxy(cfg: UpstreamConfig, timeoutMs: Int): Socket {
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(cfg.host, cfg.port), timeoutMs)
            raw.tcpNoDelay = true
            if (cfg.type == ProxyType.HTTPS) {
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, cfg.host, cfg.port, true) as SSLSocket
                ssl.soTimeout = timeoutMs
                ssl.startHandshake()
                return ssl
            }
            return raw
        } catch (e: Exception) {
            runCatching { raw.close() }
            throw ProxyFailure("Прокси недоступен: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun basicAuth(cfg: UpstreamConfig): String? =
        if (cfg.login.isEmpty()) null
        else "Basic " + android.util.Base64.encodeToString("${cfg.login}:${cfg.password}".toByteArray(), android.util.Base64.NO_WRAP)

    private fun hostPort(host: String, port: Int) = if (host.contains(':') && !host.startsWith("[")) "[$host]:$port" else "$host:$port"

    private fun httpConnect(s: Socket, cfg: UpstreamConfig, host: String, port: Int) {
        val hp = hostPort(host, port)
        val sb = StringBuilder("CONNECT $hp HTTP/1.1\r\nHost: $hp\r\nProxy-Connection: keep-alive\r\n")
        basicAuth(cfg)?.let { sb.append("Proxy-Authorization: $it\r\n") }
        sb.append("\r\n")
        try {
            s.getOutputStream().apply { write(sb.toString().toByteArray()); flush() }
            val head = readHead(s.getInputStream())
            val status = head.lineSequence().first().split(" ").getOrNull(1)?.toIntOrNull() ?: 0
            when {
                status in 200..299 -> return
                status == 407 -> throw ProxyFailure("Прокси отклонил логин/пароль (407)", auth = true)
                status == 502 || status == 503 || status == 504 || status == 403 || status == 400 -> throw TargetFailure("Прокси вернул $status для $hp")
                else -> throw ProxyFailure("Неожиданный ответ прокси: $status")
            }
        } catch (e: ProxyFailure) { throw e } catch (e: TargetFailure) { throw e
        } catch (e: IOException) { throw ProxyFailure("Обрыв при CONNECT: ${e.message}") }
    }

    private fun socks5(s: Socket, cfg: UpstreamConfig, host: String, port: Int) {
        val out = s.getOutputStream(); val inp = s.getInputStream()
        try {
            val useAuth = cfg.login.isNotEmpty()
            if (useAuth) out.write(byteArrayOf(5, 2, 0, 2)) else out.write(byteArrayOf(5, 1, 0))
            out.flush()
            val g = readN(inp, 2)
            if (g[0].toInt() != 5) throw ProxyFailure("Это не SOCKS5-сервер")
            when (g[1].toInt() and 0xff) {
                0x00 -> {}
                0x02 -> {
                    val u = cfg.login.toByteArray(); val p = cfg.password.toByteArray()
                    if (u.size > 255 || p.size > 255) throw ProxyFailure("Слишком длинный логин/пароль", auth = true)
                    out.write(byteArrayOf(1, u.size.toByte()) + u + byteArrayOf(p.size.toByte()) + p); out.flush()
                    val r = readN(inp, 2)
                    if (r[1].toInt() != 0) throw ProxyFailure("SOCKS5: неверный логин/пароль", auth = true)
                }
                else -> throw ProxyFailure("SOCKS5: нет подходящего метода авторизации", auth = true)
            }
            // CONNECT. Имя узла передаётся прокси как есть (ATYP=3) — DNS на стороне прокси.
            val req = java.io.ByteArrayOutputStream()
            req.write(byteArrayOf(5, 1, 0))
            when {
                ipv4.matches(host) -> { req.write(1); req.write(InetAddress.getByName(host).address) }
                host.contains(':') -> { req.write(4); req.write(Inet6Address.getByName(host.trim('[', ']')).address) }
                else -> { val b = host.toByteArray(); if (b.size > 255) throw TargetFailure("Слишком длинное имя узла"); req.write(3); req.write(b.size); req.write(b) }
            }
            req.write(port shr 8); req.write(port and 0xff)
            out.write(req.toByteArray()); out.flush()
            val h = readN(inp, 4)
            val rep = h[1].toInt() and 0xff
            when (h[3].toInt()) {
                1 -> readN(inp, 4 + 2)
                4 -> readN(inp, 16 + 2)
                3 -> { val l = readN(inp, 1)[0].toInt() and 0xff; readN(inp, l + 2) }
                else -> throw ProxyFailure("SOCKS5: некорректный ответ")
            }
            if (rep != 0) {
                if (rep == 2) throw ProxyFailure("SOCKS5: соединение запрещено правилами прокси", auth = true)
                throw TargetFailure("SOCKS5: ошибка узла (код $rep)")
            }
        } catch (e: ProxyFailure) { throw e } catch (e: TargetFailure) { throw e
        } catch (e: IOException) { throw ProxyFailure("Обрыв SOCKS5: ${e.message}") }
    }

    /** Проверка «жив ли прокси» без обращения к сайтам: TCP(+TLS) и, для SOCKS5, рукопожатие/авторизация. */
    fun probe(cfg: UpstreamConfig, timeoutMs: Int = 8000) {
        if (cfg.isDirect) return
        val s = openToProxy(cfg, timeoutMs)
        try {
            s.soTimeout = timeoutMs
            if (cfg.type == ProxyType.SOCKS5) {
                val out = s.getOutputStream(); val inp = s.getInputStream()
                val useAuth = cfg.login.isNotEmpty()
                if (useAuth) out.write(byteArrayOf(5, 2, 0, 2)) else out.write(byteArrayOf(5, 1, 0)); out.flush()
                val g = readN(inp, 2)
                if (g[0].toInt() != 5) throw ProxyFailure("Это не SOCKS5-сервер")
                if ((g[1].toInt() and 0xff) == 0x02) {
                    val u = cfg.login.toByteArray(); val p = cfg.password.toByteArray()
                    out.write(byteArrayOf(1, u.size.toByte()) + u + byteArrayOf(p.size.toByte()) + p); out.flush()
                    if (readN(inp, 2)[1].toInt() != 0) throw ProxyFailure("SOCKS5: неверный логин/пароль", auth = true)
                } else if ((g[1].toInt() and 0xff) == 0xff) throw ProxyFailure("SOCKS5: авторизация не принята", auth = true)
            }
        } catch (e: ProxyFailure) { throw e } catch (e: IOException) { throw ProxyFailure("Прокси не отвечает: ${e.message}")
        } finally { runCatching { s.close() } }
    }

    fun readN(inp: InputStream, n: Int): ByteArray {
        val b = ByteArray(n); var off = 0
        while (off < n) { val r = inp.read(b, off, n - off); if (r < 0) throw IOException("EOF"); off += r }
        return b
    }

    /** Читает заголовки до пустой строки, не потребляя тело. */
    fun readHead(inp: InputStream, limit: Int = 65536): String {
        val sb = StringBuilder(); var state = 0
        while (sb.length < limit) {
            val c = inp.read(); if (c < 0) throw IOException("EOF в заголовках")
            sb.append(c.toChar())
            state = when {
                c == '\r'.code && (state == 0 || state == 2) -> state + 1
                c == '\n'.code && (state == 1 || state == 3) -> state + 1
                else -> 0
            }
            if (state == 4) return sb.toString()
        }
        throw IOException("Слишком длинные заголовки")
    }
}
