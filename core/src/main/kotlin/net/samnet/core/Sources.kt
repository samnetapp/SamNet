package net.samnet.core

import kotlinx.serialization.Serializable

/** A public place free configs are collected from. */
@Serializable
data class FreeSource(
    val id: String,
    val title: String,
    val url: String,
    val kind: String = "sub",      // sub = raw/base64 list, tg = Telegram channel web preview
    val enabled: Boolean = true,
    val builtIn: Boolean = true,
)

object DefaultSources {
    private fun gh(id: String, title: String, path: String, on: Boolean = true) =
        FreeSource(id, title, "https://raw.githubusercontent.com/$path", "sub", on)

    private fun tg(ch: String, on: Boolean = true) = FreeSource("tg-$ch", "@$ch", "https://t.me/s/$ch", "tg", on)

    /** Checked live on 2027-01-01: every entry answered and held configs. */
    val all: List<FreeSource> = listOf(
        gh("barry1", "barry-far Sub1", "barry-far/V2ray-Config/main/Sub1.txt"),
        gh("matin", "MatinGhanbari", "MatinGhanbari/v2ray-configs/main/subscriptions/v2ray/all_sub.txt"),
        gh("taheri", "MhdiTaheri mix", "MhdiTaheri/V2rayCollector/main/sub/mix"),
        gh("10ium", "10ium HighSpeed", "10ium/free-config/main/HighSpeed.txt"),
        gh("nirevil", "NiREvil SSTime", "NiREvil/vless/main/sub/SSTime"),
        gh("anon", "multi-proxy-config-fetcher", "4n0nymou3/multi-proxy-config-fetcher/main/configs/proxy_configs.txt"),
        gh("mahdi0024", "ProxyCollector", "Mahdi0024/ProxyCollector/master/sub/proxies.txt"),
        gh("iran", "V2rayCollector Iran", "youfoundamin/V2rayCollector/main/mixed_iran.txt"),
        gh("tgparse", "TGParse mixed", "Surfboardv2ray/TGParse/main/splitted/mixed"),
        gh("ermaozi", "get_subscribe", "ermaozi/get_subscribe/main/subscribe/v2ray.txt"),
        gh("nomorewalls", "NoMoreWalls", "peasoft/NoMoreWalls/master/list_raw.txt"),
        gh("v2rayroot", "V2RayRoot VLESS", "V2RayRoot/V2RayConfig/main/Config/vless.txt"),
        gh("rooster", "openproxylist", "roosterkid/openproxylist/main/V2RAY_RAW.txt"),
        gh("kwin", "Kwinshadow mix", "Kwinshadow/TelegramV2rayCollector/main/sublinks/mix.txt"),
        gh("aliilapro", "ALIILAPRO", "ALIILAPRO/v2rayNG-Config/main/sub.txt", false),
        gh("aggregator", "V2RayAggregator", "mahdibland/V2RayAggregator/master/sub/sub_merge.txt", false),
        gh("soli", "SoliSpirit", "SoliSpirit/v2ray-configs/main/all_configs.txt", false),
        gh("hamed", "port-based VLESS", "hamedcode/port-based-v2ray-configs/main/sub/vless.txt", false),
        gh("barry-ss", "barry-far Shadowsocks", "barry-far/V2ray-Config/main/Splitted-By-Protocol/ss.txt"),
        gh("barry-trojan", "barry-far Trojan", "barry-far/V2ray-Config/main/Splitted-By-Protocol/trojan.txt"),
        gh("eternity", "ShadowsocksAggregator", "mahdibland/ShadowsocksAggregator/master/Eternity.txt"),
        gh("v2go", "Danialsamadi v2go", "Danialsamadi/v2go/main/AllConfigsSub.txt"),
        gh("hamedp", "Sub Checker final", "hamedp-71/Sub_Checker_Creator/main/final.txt"),
        gh("soli-vless", "SoliSpirit VLESS", "SoliSpirit/v2ray-configs/main/Protocols/vless.txt"),
        gh("pawdroid", "Pawdroid", "Pawdroid/Free-servers/main/sub"),
        gh("freefq", "freefq", "freefq/free/master/v2"),
        gh("matin-hy2", "MatinGhanbari Hysteria2", "MatinGhanbari/v2ray-configs/main/subscriptions/filtered/subs/hysteria2.txt"),
        FreeSource("vpngate", "VPN Gate (OpenVPN)", VpnGate.URL, "vpngate"),
        tg("v2ray_configs_pool"), tg("prrofile_purple"), tg("V2ray_Alpha"), tg("Outline_Vpn"),
        tg("Farah_VPN"), tg("v2rayNG_Matsuri"), tg("v2rayngvpn"), tg("oneclickvpnkeys"),
        tg("lrnbymaa"), tg("shadowsocksm"), tg("DirectVPN"), tg("VlessConfig"), tg("vpnfail_v2ray"),
        tg("PrivateVPNs"), tg("V2rayNG_Fast"), tg("ELiV2RAY", false),
        tg("ConfigsHUB"), tg("v2rayng_org"), tg("WireVpnGuard"), tg("Hiddify"), tg("proxy_kafee"), tg("vmessorg"), tg("customv2ray"),
        tg("FreeVlessVpn"), tg("iP_CF"), tg("Awlix_ir"),
    )

    /** MTProto proxy sources for Telegram. */
    val telegramProxySources = listOf(
        "https://raw.githubusercontent.com/SoliSpirit/mtproto/master/all_proxies.txt",
        "https://t.me/s/ProxyMTProto", "https://t.me/s/MTP_roto", "https://t.me/s/Myporoxy",
        "https://t.me/s/ShadowProxy66", "https://t.me/s/proxy_mtm",
    )
}

/** Fetches every enabled source and returns unique, runnable links. */
object Collector {
    data class Result(val links: List<Pair<String, Node>>, val perSource: Map<String, Int>, val errors: Map<String, String>, val sourceOf: Map<String, String> = emptyMap())

    /** Optional fallback fetcher (the Apps Script relay) used when a direct fetch fails. */
    @Volatile var fallback: ((String) -> String)? = null

    fun fetchSource(s: FreeSource, timeoutMs: Int = 20000): String =
        runCatching { Net.get(s.url, timeoutMs) }.getOrElse { e -> fallback?.invoke(s.url) ?: throw e }

    private fun nodesOf(s: FreeSource, body: String): List<Pair<String, Node>> = if (s.kind == "vpngate") VpnGate.parse(body) else Extractor.nodes(body)

    fun collect(sources: List<FreeSource>, parallel: Int = 8, limitPerSource: Int = 400): Result {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(parallel)
        try {
            val futures = sources.filter { it.enabled }.associateWith { s ->
                pool.submit<List<Pair<String, Node>>> {
                    val body = fetchSource(s)
                    // newest first: Telegram pages list oldest first, raw lists usually newest first
                    val nodes = nodesOf(s, body)
                    (if (s.kind == "tg") nodes.reversed() else nodes).take(limitPerSource)
                }
            }
            val seen = HashSet<String>()
            val out = ArrayList<Pair<String, Node>>()
            val per = LinkedHashMap<String, Int>()
            val errors = LinkedHashMap<String, String>()
            // interleave sources so one big list does not crowd out the rest
            val src = HashMap<String, String>()
            val lists = futures.mapNotNull { (s, f) ->
                runCatching { f.get() }.onFailure { errors[s.id] = it.cause?.message ?: it.message ?: "error" }.getOrNull()?.also { l -> per[s.id] = l.size; l.forEach { src.putIfAbsent(it.second.key, s.id) } }
            }
            var i = 0
            while (lists.any { i < it.size }) {
                for (l in lists) if (i < l.size) {
                    val (link, node) = l[i]
                    if (seen.add(node.key)) out.add(link to node)
                }
                i++
            }
            return Result(out, per, errors, src)
        } finally {
            pool.shutdownNow()
        }
    }
}

/** MTProto proxies for Telegram. */
data class TgProxy(val server: String, val port: Int, val secret: String) {
    val link get() = "https://t.me/proxy?server=$server&port=$port&secret=$secret"
    val tgLink get() = "tg://proxy?server=$server&port=$port&secret=$secret"
}

object TgProxies {
    private val re = Regex("(?:tg://proxy|https?://t\\.me/proxy)\\?([^\\s\"'<>]+)")
    fun parse(text: String): List<TgProxy> {
        val t = Extractor.unescapeHtml(text)
        return re.findAll(t).mapNotNull { m ->
            val q = m.groupValues[1].split('&').associate { it.substringBefore('=').lowercase() to LinkParser.decode(it.substringAfter('=', "")) }
            val s = q["server"] ?: return@mapNotNull null
            val p = q["port"]?.toIntOrNull() ?: return@mapNotNull null
            val sec = q["secret"] ?: return@mapNotNull null
            TgProxy(s, p, sec)
        }.distinctBy { "${it.server}:${it.port}" }.toList()
    }
}

/** Reads a public Telegram channel through its t.me/s web preview. */
object TgChannel {
    data class Post(val id: Long, val text: String, val date: String, val views: String, val links: List<String>, val proxies: List<TgProxy>)
    data class Page(val channel: String, val title: String, val description: String, val posts: List<Post>)

    fun normalize(input: String): String = input.trim()
        .removePrefix("https://").removePrefix("http://").removePrefix("t.me/s/").removePrefix("t.me/").removePrefix("@")
        .substringBefore('/').substringBefore('?')

    fun fetch(channel: String, before: Long? = null): Page {
        val ch = normalize(channel)
        val html = Net.get("https://t.me/s/$ch" + (before?.let { "?before=$it" } ?: ""))
        return parse(ch, html)
    }

    fun parse(ch: String, html: String): Page {
        val title = Regex("<div class=\"tgme_channel_info_header_title\"[^>]*>([\\s\\S]*?)</div>").find(html)?.groupValues?.get(1)?.let { Extractor.unescapeHtml(it).trim() } ?: ch
        val desc = Regex("<div class=\"tgme_channel_info_description\"[^>]*>([\\s\\S]*?)</div>").find(html)?.groupValues?.get(1)?.let { Extractor.unescapeHtml(it).trim() } ?: ""
        val blocks = html.split("<div class=\"tgme_widget_message_wrap").drop(1)
        val posts = blocks.mapNotNull { b ->
            val id = Regex("data-post=\"[^/]+/(\\d+)\"").find(b)?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
            val textHtml = Regex("<div class=\"tgme_widget_message_text[^\"]*\"[^>]*>([\\s\\S]*?)</div>").find(b)?.groupValues?.get(1) ?: ""
            val text = Extractor.unescapeHtml(textHtml).replace(Regex("[ \\t]+"), " ").trim()
            val date = Regex("datetime=\"([^\"]+)\"").find(b)?.groupValues?.get(1) ?: ""
            val views = Regex("<span class=\"tgme_widget_message_views\">([^<]*)</span>").find(b)?.groupValues?.get(1) ?: ""
            Post(id, text, date, views, Extractor.links(textHtml), TgProxies.parse(b))
        }
        return Page(ch, title, desc, posts.reversed())
    }
}

/** Volunteer OpenVPN servers listed by the VPN Gate project (University of Tsukuba), user/pass vpn/vpn. */
object VpnGate {
    const val URL = "https://www.vpngate.net/api/iphone/"
    fun parse(csv: String, max: Int = 80): List<Pair<String, Node>> = csv.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("*") && !it.startsWith("#") }
        .mapNotNull { line ->
            val f = line.split(',')
            if (f.size < 15) return@mapNotNull null
            val text = runCatching { String(java.util.Base64.getDecoder().decode(f[14].trim())) }.getOrNull() ?: return@mapNotNull null
            val n = OpenVpnProfile.parse(text, "VPN Gate ${f[6]} ${f[0]}", "vpn", "vpn") ?: return@mapNotNull null
            OpenVpnProfile.toLink(n) to n.copy(name = "VPN Gate ${f[6]} ${f[0]}")
        }.take(max).toList()
}

/** TCP reachability of MTProto proxies (the handshake itself happens inside Telegram). */
object TgProxyCheck {
    fun rtt(p: TgProxy, timeoutMs: Int = 3000): Int? = runCatching {
        val t0 = System.nanoTime()
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(p.server, p.port), timeoutMs) }
        ((System.nanoTime() - t0) / 1_000_000).toInt().coerceAtLeast(1)
    }.getOrNull()
}
