package net.samnet.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.math.BigInteger
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64

/** X25519 (RFC 7748) in plain Kotlin, used for WireGuard keys. */
object X25519 {
    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24 = BigInteger.valueOf(121665)

    private fun clamp(k: ByteArray): ByteArray = k.copyOf().also {
        it[0] = (it[0].toInt() and 248).toByte()
        it[31] = ((it[31].toInt() and 127) or 64).toByte()
    }

    private fun le(b: ByteArray) = BigInteger(1, b.reversedArray())
    private fun toLe(x: BigInteger): ByteArray {
        val be = x.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
        val out = ByteArray(32)
        for (i in be.indices) out[i] = be[be.size - 1 - i]
        return out
    }

    fun scalarMult(scalar: ByteArray, u: ByteArray): ByteArray {
        val k = le(clamp(scalar))
        val uu = u.copyOf().also { it[31] = (it[31].toInt() and 127).toByte() }
        val x1 = le(uu).mod(P)
        var x2 = BigInteger.ONE; var z2 = BigInteger.ZERO
        var x3 = x1; var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val kt = if (k.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap == 1) { val a = x2; x2 = x3; x3 = a; val b = z2; z2 = z3; z3 = b }
            swap = kt
            val a = x2.add(z2).mod(P); val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P); val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P); val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P); val cb = c.multiply(b).mod(P)
            x3 = da.add(cb).pow(2).mod(P)
            z3 = x1.multiply(da.subtract(cb).pow(2)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e))).mod(P)
        }
        if (swap == 1) { x2 = x3; z2 = z3 }
        return toLe(x2.multiply(z2.modPow(P.subtract(BigInteger.TWO), P)).mod(P))
    }

    fun publicKey(priv: ByteArray): ByteArray = scalarMult(priv, ByteArray(32).also { it[0] = 9 })

    /** (private, public) as base64, the WireGuard text form. */
    fun keyPair(): Pair<String, String> {
        val priv = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = clamp(priv)
        val b64 = Base64.getEncoder()
        return b64.encodeToString(c) to b64.encodeToString(publicKey(c))
    }
}

/** A registered Cloudflare WARP device. */
@Serializable
data class WarpAccount(
    val id: String,
    val token: String,
    val privateKey: String,
    val peerPublicKey: String,
    val v4: String,
    val v6: String,
    val reserved: List<Int>,
    val accountType: String = "free",
    val license: String = "",
)

/** Registers WARP devices the same way the official client does (the public wgcf flow). */
object WarpApi {
    private const val API = "https://api.cloudflareclient.com/v0a2158"
    private val headers = mapOf(
        "User-Agent" to "okhttp/3.12.1",
        "CF-Client-Version" to "a-6.30-3596",
        "Content-Type" to "application/json; charset=UTF-8",
    )
    private val json = Json { ignoreUnknownKeys = true }

    fun register(): WarpAccount {
        val (priv, pub) = X25519.keyPair()
        val body = buildJsonObject {
            put("key", pub); put("install_id", ""); put("fcm_token", "")
            put("tos", Instant.now().toString()); put("model", "PC"); put("type", "Android"); put("locale", "en_US")
        }.toString().toByteArray()
        val r = Net.request("$API/reg", "POST", body, headers, 20000)
        if (r.code !in 200..299) throw java.io.IOException("WARP register HTTP ${r.code}: ${r.text.take(200)}")
        return fromResponse(json.parseToJsonElement(r.text).jsonObject, priv, null)
    }

    private fun fromResponse(o: JsonObject, priv: String, token: String?): WarpAccount {
        val cfg = o["config"]!!.jsonObject
        val peer = cfg["peers"]!!.jsonArray.first().jsonObject
        val addr = cfg["interface"]!!.jsonObject["addresses"]!!.jsonObject
        val clientId = cfg["client_id"]?.jsonPrimitive?.content ?: ""
        val reserved = runCatching { Base64.getDecoder().decode(clientId).map { it.toInt() and 0xff } }.getOrDefault(emptyList())
        return WarpAccount(
            id = o["id"]!!.jsonPrimitive.content,
            token = token ?: o["token"]!!.jsonPrimitive.content,
            privateKey = priv,
            peerPublicKey = peer["public_key"]!!.jsonPrimitive.content,
            v4 = addr["v4"]!!.jsonPrimitive.content,
            v6 = addr["v6"]?.jsonPrimitive?.content ?: "",
            reserved = reserved,
            accountType = o["account"]?.jsonObject?.get("account_type")?.jsonPrimitive?.content ?: "free",
        )
    }

    /** Applies a WARP+ licence key to the device. */
    fun applyLicense(a: WarpAccount, license: String): WarpAccount {
        val h = headers + ("Authorization" to "Bearer ${a.token}")
        val r = Net.request("$API/reg/${a.id}/account", "PUT", buildJsonObject { put("license", license) }.toString().toByteArray(), h, 20000)
        if (r.code !in 200..299) throw java.io.IOException("licence HTTP ${r.code}: ${r.text.take(200)}")
        val type = runCatching { json.parseToJsonElement(r.text).jsonObject["account_type"]?.jsonPrimitive?.content }.getOrNull() ?: a.accountType
        return a.copy(license = license, accountType = type)
    }

    /** Known WARP endpoint IPs and UDP ports; the scanner tries combinations of these. */
    val endpointPrefixes = listOf("162.159.192.", "162.159.193.", "162.159.195.", "188.114.96.", "188.114.97.", "188.114.98.", "188.114.99.")
    val endpointPorts = listOf(2408, 500, 1701, 4500, 854, 859, 864, 878, 880, 890, 891, 894, 903, 908, 928, 934, 939, 942, 943, 945, 946, 955, 968, 987, 988, 1002, 1010, 1014, 1018, 1070, 1074, 1180, 1387, 1843, 2371, 2506, 3138, 3476, 3581, 3854, 4177, 4198, 4233, 5279, 5956, 7103, 7152, 7156, 7281, 7559, 8319, 8742, 8854, 8886)
    const val defaultEndpoint = "162.159.192.1:2408"

    fun node(a: WarpAccount, endpoint: String = defaultEndpoint, name: String = "WARP"): Node {
        val host = endpoint.substringBeforeLast(':').trim('[', ']')
        val port = endpoint.substringAfterLast(':').toIntOrNull() ?: 2408
        return Node(
            protocol = Proto.WIREGUARD, name = name, server = host, port = port,
            privateKey = a.privateKey, publicKey = a.peerPublicKey,
            localAddress = listOfNotNull("${a.v4}/32", a.v6.takeIf { it.isNotEmpty() }?.let { "$it/128" }),
            reserved = a.reserved, mtu = 1280, network = "udp",
        )
    }

    /**
     * WARP in WARP: the inner device's WireGuard runs inside the outer one, so the exit
     * is the inner device and the outer hides it from the local network.
     */
    fun warpInWarp(outer: WarpAccount, inner: WarpAccount, endpoint: String = defaultEndpoint): List<JsonObject> {
        val o = XrayConfig.outbound(node(outer, endpoint, "WARP outer"), "warp-outer")
        val i = XrayConfig.outbound(node(inner, defaultEndpoint, "WARP inner"), "proxy")
        val ss = buildJsonObject { putJsonObject("sockopt") { put("dialerProxy", "warp-outer") } }
        return listOf(JsonObject(i + ("streamSettings" to ss)), o)
    }
}
