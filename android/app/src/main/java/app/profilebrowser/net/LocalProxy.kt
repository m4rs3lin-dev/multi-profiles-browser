package app.profilebrowser.net

import app.profilebrowser.data.ProxyType
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class TunnelState { CONNECTING, UP, DOWN }

/**
 * Локальный HTTP/CONNECT-прокси на 127.0.0.1:<случайный порт>. WebView (через ProxyController) ходит только сюда,
 * а он туннелирует в upstream HTTP/HTTPS/SOCKS5 с логином и паролем.
 *
 * KILL SWITCH: если upstream недоступен — состояние DOWN, все активные туннели рвутся,
 * новые запросы получают 503. Прямых соединений (fallback на DIRECT) нет вообще.
 */
class LocalProxy(
    private val upstream: UpstreamConfig,
    private val onState: (TunnelState, String) -> Unit,
) {
    private val server = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    @Volatile var state = TunnelState.CONNECTING; private set
    @Volatile var lastError = ""; private set
    @Volatile private var running = true
    private val failures = AtomicInteger(0)
    val localDnsLookups = AtomicInteger(0)
    val bytesTotal = java.util.concurrent.atomic.AtomicLong(0)
    private val pool = Executors.newCachedThreadPool()
    private val active: MutableSet<Socket> = Collections.synchronizedSet(HashSet())

    fun start() {
        pool.execute { acceptLoop() }
        pool.execute { healthLoop() }
    }

    fun stop() {
        running = false
        runCatching { server.close() }
        closeAll()
        pool.shutdownNow()
    }

    /** Принудительная повторная проверка (кнопка «Повторить»). */
    fun recheck() = pool.execute { probeNow() }

    private fun setState(s: TunnelState, err: String = "") {
        val changed = state != s
        state = s; lastError = err
        if (changed) {
            if (s == TunnelState.DOWN) closeAll()   // разорвать всё, что уже открыто
            onState(s, err)
        }
    }

    private fun closeAll() {
        synchronized(active) { active.toList() }.forEach { runCatching { it.close() } }
        active.clear()
    }

    private fun probeNow() {
        try {
            Upstream.probe(upstream)
            failures.set(0)
            setState(TunnelState.UP)
        } catch (e: Exception) {
            failures.set(2)
            setState(TunnelState.DOWN, e.message ?: "")
        }
    }

    private fun healthLoop() {
        probeNow()
        while (running) {
            try { Thread.sleep(if (state == TunnelState.UP) 7000 else 3000) } catch (_: InterruptedException) { return }
            if (!running) return
            probeNow()
        }
    }

    private fun acceptLoop() {
        while (running) {
            val c = try { server.accept() } catch (e: IOException) { return }
            pool.execute { handle(c) }
        }
    }

    private fun track(s: Socket) { active.add(s) }

    private fun handle(client: Socket) {
        var remote: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 30000
            track(client)
            val cin = BufferedInputStream(client.getInputStream(), 16384)
            val cout = client.getOutputStream()
            val head = Upstream.readHead(cin)
            if (state != TunnelState.UP) { reject(cout, 503, "Прокси недоступен (kill switch)"); return }
            val lines = head.split("\r\n").filter { it.isNotEmpty() }
            val parts = lines[0].split(" ")
            if (parts.size < 3) { reject(cout, 400, "Bad request"); return }
            val method = parts[0]; val target = parts[1]; val ver = parts[2]
            client.soTimeout = 0

            if (method.equals("CONNECT", true)) {
                val (host, port) = splitHostPort(target, 443)
                remote = open(host, port)
                cout.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray()); cout.flush()
                pipe(client, cin, cout, remote)
                return
            }

            // Обычный http:// запрос в absolute-form
            val uri = try { URI(target) } catch (e: Exception) { reject(cout, 400, "Bad URL"); return }
            val host = uri.host ?: run { reject(cout, 400, "No host"); return }
            val port = if (uri.port > 0) uri.port else 80
            val path = (uri.rawPath.takeUnless { it.isNullOrEmpty() } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
            val hdrs = lines.drop(1).filterNot {
                val n = it.substringBefore(':').trim().lowercase()
                n == "proxy-connection" || n == "connection" || n == "proxy-authorization" || n == "keep-alive"
            }
            val viaHttpProxy = upstream.type == ProxyType.HTTP || upstream.type == ProxyType.HTTPS
            val req = StringBuilder()
            if (viaHttpProxy) {
                remote = Upstream.openToProxy(upstream, 15000)
                track(remote)
                req.append("$method $target $ver\r\n")
                Upstream.basicAuth(upstream)?.let { req.append("Proxy-Authorization: $it\r\n") }
            } else {
                remote = open(host, port)
                req.append("$method $path $ver\r\n")
            }
            hdrs.forEach { req.append(it).append("\r\n") }
            req.append("Connection: close\r\n\r\n")
            remote.getOutputStream().apply { write(req.toString().toByteArray()); flush() }
            pipe(client, cin, cout, remote)
        } catch (e: ProxyFailure) {
            noteFailure(e)
            runCatching { reject(client.getOutputStream(), 502, e.message ?: "proxy") }
        } catch (e: TargetFailure) {
            runCatching { reject(client.getOutputStream(), 502, e.message ?: "target") }
        } catch (e: IOException) {
            // обрыв клиента/цели — обычное дело
        } finally {
            runCatching { client.close() }; runCatching { remote?.close() }
            active.remove(client); remote?.let { active.remove(it) }
        }
    }

    private fun open(host: String, port: Int): Socket {
        val s = try {
            Upstream.connect(upstream, host, port, onLocalDns = { localDnsLookups.incrementAndGet() })
        } catch (e: ProxyFailure) { throw e } catch (e: TargetFailure) { throw e
        } catch (e: IOException) {
            if (upstream.isDirect) throw TargetFailure(e.message ?: "connect") else throw ProxyFailure(e.message ?: "connect")
        }
        failures.set(0)
        track(s)
        return s
    }

    private fun noteFailure(e: ProxyFailure) {
        if (failures.incrementAndGet() >= 2 || e.auth) setState(TunnelState.DOWN, e.message ?: "")
    }

    private fun reject(out: OutputStream, code: Int, msg: String) {
        val body = "<html><meta charset=utf-8><body style='font-family:sans-serif'><h3>$msg</h3></body></html>".toByteArray()
        val reason = if (code == 503) "Service Unavailable" else if (code == 502) "Bad Gateway" else "Bad Request"
        out.write("HTTP/1.1 $code $reason\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\nX-PB-Kill-Switch: 1\r\n\r\n".toByteArray())
        out.write(body); out.flush()
    }

    private fun splitHostPort(t: String, def: Int): Pair<String, Int> {
        if (t.startsWith("[")) {
            val e = t.indexOf(']')
            return t.substring(1, e) to (t.substring(e + 1).removePrefix(":").toIntOrNull() ?: def)
        }
        val i = t.lastIndexOf(':')
        return if (i < 0) t to def else t.substring(0, i) to (t.substring(i + 1).toIntOrNull() ?: def)
    }

    private fun pipe(client: Socket, cin: InputStream, cout: OutputStream, remote: Socket) {
        val t = Thread {
            copy(cin, remote.getOutputStream())
            runCatching { remote.shutdownOutput() }
        }
        t.isDaemon = true; t.start()
        copy(remote.getInputStream(), cout)
        runCatching { client.shutdownOutput() }
        runCatching { t.join(2000) }
    }

    private fun copy(i: InputStream, o: OutputStream) {
        val buf = ByteArray(16384)
        try {
            while (true) {
                val n = i.read(buf); if (n < 0) break
                o.write(buf, 0, n); o.flush(); bytesTotal.addAndGet(n.toLong())
            }
        } catch (_: IOException) {}
    }
}
