package net.samnet.core

import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Country lookup for IPv4 addresses from a v2ray-format geoip.dat
 * (GeoIPList { repeated GeoIP entry = 1 }, GeoIP { string country_code = 1; repeated CIDR cidr = 2 },
 * CIDR { bytes ip = 1; uint32 prefix = 2 }). Only IPv4 ranges are kept.
 */
class GeoIp private constructor(private val starts: IntArray, private val ends: IntArray, private val cc: ShortArray, private val names: List<String>) {

    fun country(ip: String): String? {
        val addr = runCatching { InetAddress.getByName(ip) }.getOrNull() as? Inet4Address ?: return null
        val b = addr.address
        val v = ((b[0].toInt() and 255) shl 24) or ((b[1].toInt() and 255) shl 16) or ((b[2].toInt() and 255) shl 8) or (b[3].toInt() and 255)
        val x = v.toLong() and 0xffffffffL
        var lo = 0; var hi = starts.size - 1; var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if ((starts[mid].toLong() and 0xffffffffL) <= x) { best = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (best < 0) return null
        return if (x <= (ends[best].toLong() and 0xffffffffL)) names[cc[best].toInt()] else null
    }

    companion object {
        private val skip = setOf("PRIVATE", "CN-ONLY", "TEST", "CLOUDFLARE", "GOOGLE", "TELEGRAM", "NETFLIX", "FACEBOOK", "TWITTER", "FASTLY", "CLOUDFRONT", "TOR")

        fun load(input: InputStream): GeoIp {
            val data = input.use { it.readBytes() }
            val rS = ArrayList<Int>(); val rE = ArrayList<Int>(); val rC = ArrayList<Short>()
            val names = ArrayList<String>()
            var p = 0
            fun varint(): Long { var r = 0L; var s = 0; while (true) { val b = data[p++].toInt() and 255; r = r or ((b and 127).toLong() shl s); if (b < 128) return r; s += 7 } }
            while (p < data.size) {
                val tag = varint().toInt()
                val len = varint().toInt()
                val end = p + len
                if (tag ushr 3 != 1) { p = end; continue }
                var code = ""
                val cidrs = ArrayList<Pair<Int, Int>>()
                while (p < end) {
                    val t = varint().toInt()
                    when (t and 7) {
                        0 -> varint()
                        2 -> {
                            val l = varint().toInt(); val e = p + l
                            when (t ushr 3) {
                                1 -> code = String(data, p, l)
                                2 -> {
                                    var ip: ByteArray? = null; var prefix = 0
                                    while (p < e) {
                                        val tt = varint().toInt()
                                        if (tt and 7 == 2) { val ll = varint().toInt(); if (tt ushr 3 == 1) ip = data.copyOfRange(p, p + ll); p += ll }
                                        else { val v = varint(); if (tt ushr 3 == 2) prefix = v.toInt() }
                                    }
                                    if (ip != null && ip.size == 4) {
                                        val v = ((ip[0].toInt() and 255) shl 24) or ((ip[1].toInt() and 255) shl 16) or ((ip[2].toInt() and 255) shl 8) or (ip[3].toInt() and 255)
                                        cidrs.add(v to prefix)
                                    }
                                }
                            }
                            p = e
                        }
                        5 -> p += 4
                        1 -> p += 8
                    }
                }
                p = end
                val up = code.uppercase()
                if (up.length != 2 || up in skip) continue
                val idx = names.size.toShort(); names.add(up)
                for ((start, prefix) in cidrs) {
                    val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
                    val s = start and mask
                    rS.add(s); rE.add(s or mask.inv()); rC.add(idx)
                }
            }
            val order = rS.indices.sortedBy { rS[it].toLong() and 0xffffffffL }
            return GeoIp(IntArray(order.size) { rS[order[it]] }, IntArray(order.size) { rE[order[it]] }, ShortArray(order.size) { rC[order[it]] }, names)
        }
    }
}
