package net.samnet.core

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import java.util.zip.GZIPInputStream
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Google Apps Script relay. The user deploys [SCRIPT] as a web app in their own Google account;
 * Sam net then fetches pages (subscriptions, config lists, Telegram previews) through it.
 * The TLS connection goes to [front] (www.google.com by default) with that name as SNI, while the
 * HTTP Host header names script.google.com, so a filter only sees a connection to Google.
 */
object AppsScriptRelay {
    val SCRIPT = """
        // Sam net relay: paste into script.google.com, Deploy > New deployment > Web app,
        // Execute as: Me, Who has access: Anyone. Copy the deployment ID into Sam net.
        function doGet(e) {
          var u = e.parameter.u;
          if (!u) return ContentService.createTextOutput('ok');
          var r = UrlFetchApp.fetch(u, {muteHttpExceptions: true, followRedirects: true,
            headers: {'User-Agent': 'Mozilla/5.0 (Linux; Android 14)'}});
          return ContentService.createTextOutput(r.getResponseCode() + '\n' + Utilities.base64Encode(r.getContent()));
        }
    """.trimIndent()

    class Resp(val code: Int, val headers: Map<String, String>, val body: ByteArray)

    /** One HTTPS request to [url] whose TLS goes to [front] with SNI [front]. */
    fun fronted(url: String, front: String, timeoutMs: Int = 20000): Resp {
        val u = URI(url)
        val raw = Socket().apply { soTimeout = timeoutMs; connect(InetSocketAddress(front, 443), timeoutMs) }
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, front, 443, true) as SSLSocket
        s.sslParameters = s.sslParameters.apply { serverNames = listOf(SNIHostName(front)) }
        s.use {
            it.startHandshake()
            val path = (u.rawPath.ifEmpty { "/" }) + (u.rawQuery?.let { q -> "?$q" } ?: "")
            it.outputStream.write("GET $path HTTP/1.1\r\nHost: ${u.host}\r\nUser-Agent: ${Net.UA}\r\nAccept-Encoding: gzip\r\nConnection: close\r\n\r\n".toByteArray())
            it.outputStream.flush()
            return readResponse(BufferedInputStream(it.inputStream))
        }
    }

    private fun line(i: InputStream): String {
        val b = ByteArrayOutputStream()
        while (true) { val c = i.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) b.write(c) }
        return b.toString("ISO-8859-1")
    }

    private fun readResponse(i: InputStream): Resp {
        val status = line(i).split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        val h = LinkedHashMap<String, String>()
        while (true) { val l = line(i); if (l.isEmpty()) break; h[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
        var body: ByteArray = if (h["transfer-encoding"]?.contains("chunked", true) == true) {
            val out = ByteArrayOutputStream()
            while (true) {
                val n = line(i).substringBefore(';').trim().toIntOrNull(16) ?: 0
                if (n == 0) break
                val buf = ByteArray(n); var r = 0; while (r < n) { val k = i.read(buf, r, n - r); if (k < 0) break; r += k }
                out.write(buf, 0, r); line(i)
            }
            out.toByteArray()
        } else i.readBytes()
        if (h["content-encoding"]?.contains("gzip") == true) body = GZIPInputStream(body.inputStream()).readBytes()
        return Resp(status, h, body)
    }

    /** Fetches [target] through the deployed script [deploymentId]. Follows Google's redirect to googleusercontent. */
    fun fetch(deploymentId: String, target: String, front: String = "www.google.com"): String {
        var url = "https://script.google.com/macros/s/${deploymentId.trim()}/exec?u=" + URLEncoder.encode(target, "UTF-8")
        repeat(4) {
            val r = fronted(url, front)
            if (r.code in 300..399 && r.headers["location"] != null) { url = r.headers["location"]!!; return@repeat }
            val text = String(r.body)
            if (r.code != 200) throw java.io.IOException("relay HTTP ${r.code}")
            val code = text.substringBefore('\n').trim().toIntOrNull() ?: throw java.io.IOException("relay: unexpected reply")
            if (code !in 200..299) throw java.io.IOException("HTTP $code via relay")
            return String(Base64.getDecoder().decode(text.substringAfter('\n').trim()))
        }
        throw java.io.IOException("relay: too many redirects")
    }
}
