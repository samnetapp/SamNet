package net.samnet.core

import org.junit.Assert.*
import org.junit.Test
import java.security.KeyFactory
import java.security.spec.NamedParameterSpec
import java.util.Base64
import javax.crypto.KeyAgreement

class ParserTest {
    @Test fun vlessReality() {
        val n = LinkParser.parse("vless://0b5c1f0e-1111-2222-3333-444455556666@1.2.3.4:443?security=reality&sni=www.speedtest.net&fp=chrome&pbk=AbCdEf&sid=ab12&type=tcp&flow=xtls-rprx-vision#%F0%9F%87%A9%F0%9F%87%AA%20Germany")!!
        assertEquals(Proto.VLESS, n.protocol); assertEquals("reality", n.security); assertEquals(443, n.port)
        assertEquals("xtls-rprx-vision", n.flow); assertEquals("DE", Extractor.flagCountry(n.name)); assertEquals("Germany", Extractor.cleanName(n.name))
        val o = XrayConfig.outbound(n, "p").toString()
        assertTrue(o.contains("\"realitySettings\"") && o.contains("\"password\":\"AbCdEf\""))
    }

    @Test fun vmessJson() {
        val js = """{"v":"2","ps":"test","add":"example.com","port":"8080","id":"0b5c1f0e-1111-2222-3333-444455556666","aid":"0","net":"ws","type":"none","host":"h.example.com","path":"/ws?ed=2048","tls":"tls","sni":"h.example.com"}"""
        val n = LinkParser.parse("vmess://" + Base64.getEncoder().encodeToString(js.toByteArray()))!!
        assertEquals("ws", n.network); assertEquals("tls", n.security); assertEquals("/ws?ed=2048", n.path)
        assertEquals(CoreEngine.XRAY, EngineRouter.engineFor(n))
        val back = LinkParser.parse(LinkExporter.build(n))!!
        assertEquals(n.copy(name = back.name), back.copy(name = back.name))
    }

    @Test fun shadowsocksForms() {
        val a = LinkParser.parse("ss://" + Base64.getEncoder().encodeToString("aes-256-gcm:pass@9.9.9.9:8388".toByteArray()) + "#x")!!
        assertEquals("aes-256-gcm", a.method); assertEquals("pass", a.password); assertEquals(8388, a.port)
        val b = LinkParser.parse("ss://" + Base64.getUrlEncoder().withoutPadding().encodeToString("chacha20-ietf-poly1305:p@ss".toByteArray()) + "@[2001:db8::1]:443#y")!!
        assertEquals("2001:db8::1", b.server); assertEquals("p@ss", b.password)
        val c = LinkParser.parse("ss://aes-128-cfb:pw@1.1.1.1:80#legacy")!!
        assertEquals(CoreEngine.SINGBOX, EngineRouter.engineFor(c))
    }

    @Test fun others() {
        val h = LinkParser.parse("hysteria2://pw@h.example:443/?sni=h.example&obfs=salamander&obfs-password=ob#hy")!!
        assertEquals(Proto.HYSTERIA2, h.protocol); assertEquals("salamander", h.obfs)
        assertTrue(XrayConfig.outbound(h, "p").toString().contains("salamander"))
        val t = LinkParser.parse("tuic://0b5c1f0e-1111-2222-3333-444455556666:pw@t.example:443?congestion_control=bbr&alpn=h3&sni=t.example#tuic")!!
        assertEquals(CoreEngine.SINGBOX, EngineRouter.engineFor(t))
        assertTrue(SingBoxConfig.outbound(t, "n0").toString().contains("\"tuic\""))
        val w = LinkParser.parse("wireguard://cHJpdg%3D%3D@engage.cloudflareclient.com:2408?publickey=bmXOC%2BF1FxEMF9dyiK2H5%2F1SUtzH0JuVo51h2wPfgyo%3D&address=172.16.0.2%2F32&reserved=1,2,3&mtu=1280#warp")!!
        assertEquals(listOf(1, 2, 3), w.reserved); assertEquals("priv", String(Base64.getDecoder().decode(w.privateKey)))
        val tr = LinkParser.parse("trojan://pw@1.2.3.4:443?security=tls&sni=a.b&type=grpc&serviceName=gs#tr")!!
        assertEquals("gs", tr.serviceName)
        val insecure = tr.copy(allowInsecure = true)
        assertEquals(CoreEngine.SINGBOX, EngineRouter.engineFor(insecure))
        assertNull(LinkParser.parse("vless://broken"))
    }

    @Test fun extractorHtml() {
        val html = "<div class=\"tgme_widget_message_text js-message_text\" dir=\"auto\"><code>vless://0b5c1f0e-1111-2222-3333-444455556666@1.2.3.4:443?type=ws&amp;security=tls&amp;path=%2F#a</code><br/>ss://YWVzLTI1Ni1nY206cHc@5.6.7.8:1#b</div>"
        val l = Extractor.links(html)
        assertEquals(2, l.size); assertTrue(l[0].contains("&security=tls"))
        val sub = Base64.getEncoder().encodeToString(l.joinToString("\n").toByteArray())
        assertEquals(2, Extractor.nodes(sub).size)
    }

    @Test fun wireguardConf() {
        val n = WireGuardConf.parse("[Interface]\nPrivateKey = aaa=\nAddress = 10.2.0.2/32\nDNS = 10.2.0.1\n[Peer]\nPublicKey = bbb=\nAllowedIPs = 0.0.0.0/0\nEndpoint = 185.159.158.1:51820\n", "proton")!!
        assertEquals("185.159.158.1", n.server); assertEquals(51820, n.port)
        assertEquals(n.copy(name = "x"), LinkParser.parse(WireGuardConf.toLink(n))!!.copy(name = "x"))
    }

    @Test fun openvpnProfile() {
        val ovpn = "client\ndev tun\nproto udp\nremote 219.100.37.1 1194\ncipher AES-128-CBC\nauth SHA1\n<ca>\n-----BEGIN CERTIFICATE-----\nAAA\n-----END CERTIFICATE-----\n</ca>\n"
        val n = OpenVpnProfile.parse(ovpn, "vpngate", "vpn", "vpn")!!
        val link = OpenVpnProfile.toLink(n)
        val back = LinkParser.parse(link)!!
        assertEquals(Proto.OPENVPN, back.protocol); assertEquals("vpn", back.username)
        val sb = SingBoxConfig.outbound(back, "n0").toString()
        assertTrue(sb.contains("openvpn-client") && sb.contains("AES-128-CBC"))
    }

    @Test fun tgProxies() {
        val t = "tg://proxy?server=1.2.3.4&port=443&secret=ee00 https://t.me/proxy?server=a.b&amp;port=88&amp;secret=dd11"
        val p = TgProxies.parse(t)
        assertEquals(2, p.size); assertEquals(88, p[1].port)
    }

    @Test fun x25519MatchesJdk() {
        repeat(5) {
            val (priv, pub) = X25519.keyPair()
            val kf = KeyFactory.getInstance("XDH")
            val jdkPriv = kf.generatePrivate(java.security.spec.XECPrivateKeySpec(NamedParameterSpec.X25519, Base64.getDecoder().decode(priv)))
            val kpg = java.security.KeyPairGenerator.getInstance("X25519"); val other = kpg.generateKeyPair()
            val ka = KeyAgreement.getInstance("XDH"); ka.init(jdkPriv); ka.doPhase(other.public, true)
            val jdkShared = ka.generateSecret()
            val otherU = (other.public as java.security.interfaces.XECPublicKey).u
            val u = otherU.toByteArray().reversedArray().copyOf(32)
            assertArrayEquals(jdkShared, X25519.scalarMult(Base64.getDecoder().decode(priv), u))
            assertEquals(44, pub.length)
        }
    }

    @Test fun tunnelConfigShape() {
        val n = LinkParser.parse("vless://0b5c1f0e-1111-2222-3333-444455556666@1.2.3.4:443?security=tls&sni=a.b&type=ws&path=%2F#a")!!
        val cfg = XrayConfig.tunnel(listOf(XrayConfig.outbound(n, "p1"), XrayConfig.outbound(n, "p2")), TunnelOptions(bypassIran = true, fragment = true))
        assertTrue(cfg.contains("\"leastPing\"") && cfg.contains("\"burstObservatory\"") && cfg.contains("dialerProxy"))
    }

    @Test fun cleanIp() {
        val ips = CleanIpScanner.randomIps(CleanIpScanner.cloudflareRanges, 50)
        assertEquals(50, ips.size)
        val n = LinkParser.parse("vless://0b5c1f0e-1111-2222-3333-444455556666@cdn.example.com:443?security=tls&type=ws&host=cdn.example.com&path=%2F#a")!!
        val m = CleanIpScanner.applyTo(n, "104.16.1.1")!!
        assertEquals("104.16.1.1", m.server); assertEquals("cdn.example.com", m.host); assertEquals("cdn.example.com", m.sni)
    }
}

class DumpTunnel {
    @Test fun dump() {
        val n = LinkParser.parse("vless://0b5c1f0e-1111-2222-3333-444455556666@1.2.3.4:443?security=reality&sni=a.b&pbk=AbCdEfGhIjKlMnOpQrStUvWxYz0123456789abcdefg&sid=ab&type=tcp&flow=xtls-rprx-vision#a")!!
        val h = LinkParser.parse("hysteria2://pw@h.example:443/?sni=h.example&obfs=salamander&obfs-password=ob#hy")!!
        val o = TunnelOptions(bypassIran = true, fragment = true, remoteDns = listOf("https://1.1.1.1/dns-query"))
        java.io.File("/tmp/tunnel.json").writeText(XrayConfig.tunnel(listOf(XrayConfig.outbound(n, "p0"), XrayConfig.outbound(h, "p1"), XrayConfig.socksOutbound("p2", 20880)), o))
        java.io.File("/tmp/dnsonly.json").writeText(XrayConfig.dnsOnly(listOf("178.22.122.100"), o))
    }
}
