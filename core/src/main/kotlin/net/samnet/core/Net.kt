package net.samnet.core

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.zip.GZIPInputStream

/** Small HTTP client on HttpURLConnection, so the same code runs on Android and the JVM. */
object Net {
    /** When set, requests go through this local SOCKS port (the running tunnel). */
    @Volatile var socksPort: Int = 0

    const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    class Response(val code: Int, val body: ByteArray, val headers: Map<String, List<String>>) {
        val text: String get() = String(body, Charsets.UTF_8)
    }

    fun request(
        url: String,
        method: String = "GET",
        body: ByteArray? = null,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 15000,
        maxBytes: Int = 16 shl 20,
        viaProxy: Boolean = true,
    ): Response {
        val proxy = if (viaProxy && socksPort > 0) Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort)) else Proxy.NO_PROXY
        val c = URL(url).openConnection(proxy) as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.requestMethod = method
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Encoding", "gzip")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body) }
        }
        try {
            val code = c.responseCode
            val stream = (if (code >= 400) c.errorStream else c.inputStream) ?: return Response(code, ByteArray(0), c.headerFields.filterKeys { it != null })
            val input = if (c.contentEncoding.equals("gzip", true)) GZIPInputStream(stream) else stream
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            input.use {
                while (true) {
                    val r = it.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    if (out.size() > maxBytes) break
                }
            }
            return Response(code, out.toByteArray(), c.headerFields.filterKeys { it != null })
        } finally {
            c.disconnect()
        }
    }

    fun get(url: String, timeoutMs: Int = 15000, viaProxy: Boolean = true): String {
        val r = request(url, timeoutMs = timeoutMs, viaProxy = viaProxy)
        if (r.code !in 200..299) throw java.io.IOException("HTTP ${r.code}")
        return r.text
    }
}

/** What the exit looks like: IP and country, read from Cloudflare's trace page. */
data class ExitInfo(val ip: String, val country: String, val colo: String)

object ExitCheck {
    fun fetch(timeoutMs: Int = 10000): ExitInfo? = runCatching {
        val t = Net.get("https://www.cloudflare.com/cdn-cgi/trace", timeoutMs)
        val m = t.lines().associate { it.substringBefore('=') to it.substringAfter('=', "") }
        ExitInfo(m["ip"] ?: "", m["loc"] ?: "", m["colo"] ?: "")
    }.getOrNull()
}
