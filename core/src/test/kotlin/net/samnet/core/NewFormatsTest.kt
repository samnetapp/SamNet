package net.samnet.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater

class NewFormatsTest {
    @Test fun sidecarLinksRoundTrip() {
        val links = listOf(
            "dnstt://" + "ab".repeat(32) + "@t.example.com?mode=doh&resolver=https%3A%2F%2Fdns.google%2Fdns-query#d",
            "masterdns://0123456789abcdef0123456789abcdef@v.example.com?method=1&resolvers=8.8.8.8%2C1.1.1.1#m",
            "stormdns://k@v.example.com?method=2&resolvers=9.9.9.9#s",
            "cottendns://k@v.example.com#c",
            "soar://SLMZqOOm%2Bsir4bMFpHmeJPnLOhtpcUt84pCFSOtZyj4%3D@t.example.com?resolvers=8.8.8.8#so",
            "naive+https://user:pa%40ss@n.example.com:443#nv",
        )
        for (l in links) {
            val n = LinkParser.parse(l)
            assertNotNull(l, n)
            val back = LinkParser.parse(ExtraLinks.toLink(n!!)!!)!!
            assertEquals(l, n.key, back.key)
            assertTrue(l, EngineRouter.supported(n))
        }
        val d = LinkParser.parse(links[0])!!
        val spec = Sidecars.forNode(d, 1234)
        assertEquals(listOf("-doh", "https://dns.google/dns-query", "-pubkey", "ab".repeat(32), "t.example.com", "127.0.0.1:1234"), spec.args)
        val m = Sidecars.forNode(LinkParser.parse(links[1])!!, 1235)
        assertTrue(m.files["client.toml"]!!.contains("ENCRYPTION_KEY = \"0123456789abcdef0123456789abcdef\""))
        assertEquals("8.8.8.8\n1.1.1.1", m.files["resolvers.txt"])
    }

    @Test fun amneziaConfAndKey() {
        val conf = "[Interface]\nPrivateKey = aaaa\nAddress = 10.8.0.2/32\nJc = 4\nJmin = 40\nJmax = 70\nS1 = 10\nH1 = 1234\n[Peer]\nPublicKey = bbbb\nEndpoint = 5.6.7.8:51820\nAllowedIPs = 0.0.0.0/0\n"
        val n = WireGuardConf.parse(conf, "awg")!!
        assertEquals(Proto.AMNEZIAWG, n.protocol)
        assertTrue(Sidecars.forNode(n, 1080).files["wg.conf"]!!.contains("[Socks5]\nBindAddress = 127.0.0.1:1080"))
        // an Amnezia vpn:// key: qCompress(JSON) = 4-byte length + zlib
        val js = buildJsonObject {
            put("description", "My AWG"); putJsonArray("containers") { addJsonObject { putJsonObject("awg") { put("last_config", buildJsonObject { put("config", conf) }.toString()) } } }
        }.toString().toByteArray()
        val out = ByteArrayOutputStream().apply { write(byteArrayOf(0, 0, (js.size shr 8).toByte(), js.size.toByte())) }
        val def = Deflater(); def.setInput(js); def.finish(); val buf = ByteArray(65536); val k = def.deflate(buf); out.write(buf, 0, k)
        val key = "vpn://" + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
        val a = LinkParser.parse(key)!!
        assertEquals(Proto.AMNEZIAWG, a.protocol); assertEquals("My AWG", a.name); assertEquals("5.6.7.8", a.server)
    }

    @Test fun inlineWireGuardInPosts() {
        val post = "new config:<br/>[Interface]<br/>PrivateKey = cccc<br/>Address = 10.0.0.2/32<br/>[Peer]<br/>PublicKey = dddd<br/>Endpoint = 9.9.9.9:51820<br/>AllowedIPs = 0.0.0.0/0"
        val l = Extractor.nodes(post)
        assertEquals(1, l.size); assertEquals(Proto.WIREGUARD, l[0].second.protocol)
    }

    @Test fun vpnGateCsvAndOpenVpnMapping() {
        val ovpn = "client\ndev tun\nproto tcp\nremote 219.100.37.1 443\ncipher AES-128-CBC\nauth SHA1\n<ca>\nCA\n</ca>\n"
        val csv = "*vpn_servers\n#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n" +
            "h1,219.100.37.1,1,2,3,Japan,JP,1,1,1,1,x,op,msg," + Base64.getEncoder().encodeToString(ovpn.toByteArray()) + "\n*\n"
        val l = VpnGate.parse(csv)
        assertEquals(1, l.size)
        val sb = SingBoxConfig.outbound(l[0].second, "x")
        assertEquals("tcp", sb["network"]!!.jsonPrimitive.content)
        assertEquals("AES-128-CBC", sb["data_ciphers_fallback"]!!.jsonPrimitive.content)
        assertNull(sb["cipher"])
        assertFalse(sb["servers"]!!.jsonArray[0].jsonObject.containsKey("network"))
    }

    @Test fun sniAndDirectModes() {
        val frag = XrayConfig.fragmentFreedom("proxy", "50-100", "5-10")
        val rule = buildJsonObject { put("domain", buildJsonArray { add("domain:youtube.com") }); put("outboundTag", "sni-frag") }
        val cfg = Json.parseToJsonElement(XrayConfig.tunnel(listOf(frag), TunnelOptions(), false, listOf(XrayConfig.fragmentFreedom("sni-frag")), listOf(rule))).jsonObject
        val rules = cfg["routing"]!!.jsonObject["rules"]!!.jsonArray
        assertEquals("sni-frag", rules[rules.size - 2].jsonObject["outboundTag"]!!.jsonPrimitive.content)
        assertTrue(cfg["outbounds"]!!.jsonArray.any { it.jsonObject["tag"]!!.jsonPrimitive.content == "sni-frag" })
    }
}
