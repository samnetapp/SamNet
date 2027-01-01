package net.samnet.core

/** Pulls share links out of subscription bodies, Telegram pages, files or pasted text. */
object Extractor {
    private val schemes = "vless|vmess|trojan|ss|hysteria2|hy2|hysteria|tuic|wireguard|wg|anytls|socks5?|ssh|dnstt|masterdns|stormdns|cottendns|soar|awg|naive\\+https|naive\\+quic"
    private val linkRe = Regex("(?i)\\b(?:$schemes)://[^\\s<>\"'`\\u200c\\u200e\\u200f]+")

    fun unescapeHtml(s: String): String = s
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&#036;", "$").replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }

    private fun looksLikeBase64(s: String): Boolean {
        val t = s.trim()
        return t.length > 16 && !t.contains("://") && t.replace(Regex("\\s"), "").matches(Regex("[A-Za-z0-9+/=_-]+"))
    }

    /** All links found in [body], after base64 and HTML decoding. Order kept, duplicates dropped. */
    fun links(body: String): List<String> {
        var text = body
        if (looksLikeBase64(text)) runCatching { text = LinkParser.b64(text) }
        if (text.contains("<div") || text.contains("&amp;") || text.contains("<br")) text = unescapeHtml(text)
        val out = LinkedHashSet<String>()
        for (m in linkRe.findAll(text)) {
            var l = m.value.trimEnd('.', ',', ')', ']', '}', ';', '|')
            // vmess base64 bodies sometimes carry a trailing '=' run followed by junk
            if (l.length > 10) out.add(l)
        }
        return out.toList()
    }

    /** WireGuard / AmneziaWG .conf text pasted inline (Telegram posts, gists). */
    fun inlineWireGuard(body: String): List<Pair<String, Node>> {
        val t = if (body.contains("<div") || body.contains("<br")) unescapeHtml(body) else body
        return Regex("\\[Interface\\][\\s\\S]*?\\[Peer\\][\\s\\S]*?Endpoint\\s*=\\s*\\S+").findAll(t).mapNotNull { m ->
            runCatching { WireGuardConf.parse(m.value, "WireGuard") }.getOrNull()?.let { n -> (ExtraLinks.toLink(n) ?: WireGuardConf.toLink(n)) to n }
        }.toList()
    }

    /** Parses and drops what no core can run. */
    fun nodes(body: String): List<Pair<String, Node>> =
        (links(body).mapNotNull { l -> LinkParser.parse(l)?.let { l to it } } + inlineWireGuard(body)).filter { EngineRouter.supported(it.second) }

    /** Strips emoji, flags and decoration so names look clean in the UI. */
    fun cleanName(name: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i)
            val keep = !(cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x1F1E6..0x1F1FF || cp == 0xFE0F || cp == 0x200D || cp in 0xE0020..0xE007F || cp in 0x2B00..0x2BFF)
            if (keep) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString().replace(Regex("[|_]+"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { "Config" }
    }

    /** Country code from a flag emoji in the name, if any. */
    fun flagCountry(name: String): String? {
        var i = 0
        while (i < name.length) {
            val a = name.codePointAt(i)
            val n1 = Character.charCount(a)
            if (a in 0x1F1E6..0x1F1FF && i + n1 < name.length) {
                val b = name.codePointAt(i + n1)
                if (b in 0x1F1E6..0x1F1FF) return "${'A' + (a - 0x1F1E6)}${'A' + (b - 0x1F1E6)}"
            }
            i += n1
        }
        return null
    }
}
