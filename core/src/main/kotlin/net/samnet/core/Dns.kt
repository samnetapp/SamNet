package net.samnet.core

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.random.Random

data class DnsServer(val id: String, val name: String, val group: String, val primary: String, val secondary: String = "")

object DnsCatalog {
    const val SANCTION = "sanction"
    const val GAMING = "gaming"
    const val SECURE = "secure"

    val all = listOf(
        DnsServer("shecan", "Shecan", SANCTION, "178.22.122.100", "185.51.200.2"),
        DnsServer("403", "403.online", SANCTION, "10.202.10.202", "10.202.10.102"),
        DnsServer("electro", "Electro", SANCTION, "78.157.42.100", "78.157.42.101"),
        DnsServer("begzar", "Begzar", SANCTION, "185.55.226.26", "185.55.225.25"),
        DnsServer("radar", "Radar Game", GAMING, "10.202.10.10", "10.202.10.11"),
        DnsServer("electro-game", "Electro (gaming)", GAMING, "78.157.42.100", "78.157.42.101"),
        DnsServer("shatel", "Shatel", GAMING, "85.15.1.14", "85.15.1.15"),
        DnsServer("cloudflare", "Cloudflare", SECURE, "1.1.1.1", "1.0.0.1"),
        DnsServer("google", "Google", SECURE, "8.8.8.8", "8.8.4.4"),
        DnsServer("quad9", "Quad9", SECURE, "9.9.9.9", "149.112.112.112"),
        DnsServer("adguard", "AdGuard (blocks ads)", SECURE, "94.140.14.14", "94.140.15.15"),
        DnsServer("opendns", "OpenDNS", SECURE, "208.67.222.222", "208.67.220.220"),
    )

    /** One real A query for [name]; returns the round trip in ms, or null when no answer came back. */
    fun probe(server: String, name: String = "www.google.com", timeoutMs: Int = 2500): Int? {
        val id = Random.nextInt(0, 65535)
        val q = java.io.ByteArrayOutputStream().apply {
            write(id shr 8); write(id and 255); write(1); write(0); write(0); write(1); repeat(6) { write(0) }
            name.split('.').forEach { l -> write(l.length); write(l.toByteArray()) }
            write(0); write(0); write(1); write(0); write(1)
        }.toByteArray()
        return runCatching {
            DatagramSocket().use { s ->
                s.soTimeout = timeoutMs
                val t0 = System.nanoTime()
                s.send(DatagramPacket(q, q.size, InetAddress.getByName(server), 53))
                val buf = ByteArray(1500)
                val p = DatagramPacket(buf, buf.size)
                while (true) {
                    s.receive(p)
                    if (p.length >= 12 && ((buf[0].toInt() and 255) shl 8 or (buf[1].toInt() and 255)) == id) break
                }
                val rcode = buf[3].toInt() and 15
                val answers = ((buf[6].toInt() and 255) shl 8) or (buf[7].toInt() and 255)
                if (rcode != 0 || answers == 0) null else ((System.nanoTime() - t0) / 1_000_000).toInt()
            }
        }.getOrNull()
    }
}

/**
 * Finds Cloudflare edge IPs that answer quickly from this network: a TCP connect, a TLS
 * handshake with the given SNI and an HTTP request for /cdn-cgi/trace on each candidate.
 */
object CleanIpScanner {
    val cloudflareRanges = listOf(
        "173.245.48.0/20", "103.21.244.0/22", "103.22.200.0/22", "103.31.4.0/22", "141.101.64.0/18",
        "108.162.192.0/18", "190.93.240.0/20", "188.114.96.0/20", "197.234.240.0/22", "198.41.128.0/17",
        "162.158.0.0/15", "104.16.0.0/13", "104.24.0.0/14", "172.64.0.0/13", "131.0.72.0/22",
    )

    fun randomIps(ranges: List<String>, count: Int, rnd: Random = Random): List<String> {
        val parsed = ranges.map { r ->
            val (ip, pre) = r.split('/')
            val b = ip.split('.').map { it.toInt() }
            val base = (b[0] shl 24) or (b[1] shl 16) or (b[2] shl 8) or b[3]
            base to pre.toInt()
        }
        val weights = parsed.map { 1L shl (32 - it.second) }
        val total = weights.sum()
        val out = LinkedHashSet<String>()
        var guard = 0
        while (out.size < count && guard++ < count * 20) {
            var pick = rnd.nextLong(total); var i = 0
            while (pick >= weights[i]) { pick -= weights[i]; i++ }
            val (base, pre) = parsed[i]
            val host = rnd.nextLong(1L shl (32 - pre)).toInt()
            val v = base + host
            if (v and 255 == 0 || v and 255 == 255) continue
            out.add("${(v ushr 24) and 255}.${(v ushr 16) and 255}.${(v ushr 8) and 255}.${v and 255}")
        }
        return out.toList()
    }

    data class Hit(val ip: String, val tcpMs: Int, val tlsMs: Int, val colo: String)

    fun test(ip: String, sni: String = "speed.cloudflare.com", port: Int = 443, timeoutMs: Int = 2000): Hit? = runCatching {
        val s = Socket()
        val t0 = System.nanoTime()
        s.connect(InetSocketAddress(ip, port), timeoutMs)
        val tcp = ((System.nanoTime() - t0) / 1_000_000).toInt()
        s.soTimeout = timeoutMs * 2
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(s, sni, port, true) as SSLSocket
        ssl.use { t ->
            val t1 = System.nanoTime()
            t.startHandshake()
            val tls = ((System.nanoTime() - t1) / 1_000_000).toInt()
            t.outputStream.write("GET /cdn-cgi/trace HTTP/1.1\r\nHost: $sni\r\nUser-Agent: Mozilla/5.0\r\nConnection: close\r\n\r\n".toByteArray())
            val body = t.inputStream.readBytes().toString(Charsets.UTF_8)
            if (!body.contains("colo=")) return@runCatching null
            val colo = Regex("colo=(\\w+)").find(body)?.groupValues?.get(1) ?: ""
            Hit(ip, tcp, tls, colo)
        }
    }.getOrNull()

    /** Puts a clean IP in place of the address of a CDN-fronted config (ws/grpc/xhttp/httpupgrade with a host). */
    fun applyTo(n: Node, ip: String): Node? {
        if (n.network !in setOf("ws", "grpc", "xhttp", "splithttp", "httpupgrade")) return null
        val host = n.host.ifEmpty { n.sni }.ifEmpty { if (n.server.any { it.isLetter() }) n.server else "" }
        if (host.isEmpty()) return null
        return n.copy(server = ip, host = n.host.ifEmpty { host }, sni = if (n.security == "tls") n.sni.ifEmpty { host } else n.sni)
    }
}
