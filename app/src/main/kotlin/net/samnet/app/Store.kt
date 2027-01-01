package net.samnet.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.samnet.core.*
import java.io.File
import java.util.UUID

/** A saved config. [ping]: >0 working (ms), -1 untested, -2 failed the last real test. */
@Serializable
data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val link: String,
    val group: String,           // "free", "mine" or "sub:<id>"
    val protocol: String,
    val country: String = "",
    val ping: Int = -1,
    val fails: Int = 0,
    val testedAt: Long = 0,
    val source: String = "",     // free-source id or admin section it came from
) {
    fun node(): Node? = LinkParser.parse(link)?.copy(name = name)
}

@Serializable
data class Subscription(val id: String = UUID.randomUUID().toString(), val name: String, val url: String, val updatedAt: Long = 0, val count: Int = 0,
    val autoUpdate: Boolean = true, val admin: Boolean = false)

@Serializable
data class Settings(
    val lang: String = "fa",
    val accent: String = "black",
    val dark: Boolean = true,
    val mode: String = "auto",          // auto | profile | warp | warp2
    val selectedId: String = "",
    val bypassIran: Boolean = true,
    val fragment: Boolean = false,
    val autoRefreshHours: Int = 6,
    val maxFreeToTest: Int = 120,
    val lastMethod: String = "",        // section id of the last method used, shown on the connect card
    val lastLabel: String = "",
    val appMode: String = "all",        // all | bypass | only
    val apps: List<String> = emptyList(),
    val gameApps: List<String> = emptyList(),
    val dnsId: String = "shecan",
    val customDns: String = "",
    val fragmentLength: String = "100-200",
    val fragmentInterval: String = "10-20",
    val sniDomains: String = "youtube.com\ngooglevideo.com\nytimg.com\ninstagram.com\ncdninstagram.com\ntwitter.com\nx.com\ntwimg.com\ntelegram.org\nt.me",
    val torBridge: String = "snowflake",   // none | snowflake | obfs4 | webtunnel | custom
    val torCustom: String = "",
    val psiphonRegion: String = "",
    val warpEngine: String = "masque",    // masque | wg | gool | mim
    val warpExit: String = "",            // exit country for gool / mim, e.g. DE
    val masqueImpl: String = "engine",    // engine | usque
    val masqueH2: Boolean = false,
    val manifestUrl: String = DEFAULT_MANIFEST,
    val relayId: String = "",
    val relayFront: String = "www.google.com",
    val useRelay: Boolean = false,
    val widgetStyle: Int = 0,
    val onlyWorking: Boolean = true,
    val remoteDns: String = "https://1.1.1.1/dns-query",
    val pulseOrder: List<String> = listOf("auto", "engine", "warp", "psiphon", "tor"),
    val hiddenSections: List<String> = emptyList(),
)

@Serializable
data class AdminItem(val id: String = "", val section: String = "", val kind: String = "config", val name: String = "", val value: String = "", val note: String = "")

@Serializable
data class Manifest(val version: Int = 0, val updated: String = "", val notices: List<AdminItem> = emptyList(), val items: List<AdminItem> = emptyList())

@Serializable
data class WarpState(val primary: WarpAccount? = null, val inner: WarpAccount? = null, val endpoint: String = WarpApi.defaultEndpoint)

@Serializable
data class Usage(val days: Map<String, Long> = emptyMap())

@Serializable
private data class Snapshot(
    val profiles: List<Profile> = emptyList(),
    val subs: List<Subscription> = emptyList(),
    val settings: Settings = Settings(),
    val warp: WarpState = WarpState(),
    val usage: Usage = Usage(),
    val manifest: Manifest = Manifest(),
)

/** All app state, persisted as one JSON file. */
object Store {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private lateinit var file: File

    val profiles = MutableStateFlow<List<Profile>>(emptyList())
    val subs = MutableStateFlow<List<Subscription>>(emptyList())
    val settings = MutableStateFlow(Settings())
    val warp = MutableStateFlow(WarpState())
    val usage = MutableStateFlow(Usage())
    val manifest = MutableStateFlow(Manifest())

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "samnet.json")
        val s = runCatching { json.decodeFromString<Snapshot>(file.readText()) }.getOrDefault(Snapshot())
        profiles.value = s.profiles; subs.value = s.subs; settings.value = s.settings; warp.value = s.warp; usage.value = s.usage; manifest.value = s.manifest
    }

    @Synchronized fun save() {
        val t = json.encodeToString(Snapshot(profiles.value, subs.value, settings.value, warp.value, usage.value, manifest.value))
        val tmp = File(file.path + ".tmp"); tmp.writeText(t); tmp.renameTo(file)
    }

    @Synchronized fun updateProfiles(f: (List<Profile>) -> List<Profile>) { profiles.value = f(profiles.value); save() }
    fun updateSettings(f: (Settings) -> Settings) { settings.value = f(settings.value); save() }
    fun updateWarp(f: (WarpState) -> WarpState) { warp.value = f(warp.value); save() }
    @Synchronized fun updateSubs(f: (List<Subscription>) -> List<Subscription>) { subs.value = f(subs.value); save() }

    fun addUsage(bytes: Long) {
        if (bytes <= 0) return
        val day = java.time.LocalDate.now().toString()
        val m = usage.value.days.toMutableMap()
        m[day] = (m[day] ?: 0) + bytes
        usage.value = Usage(m.toSortedMap().entries.toList().takeLast(30).associate { it.key to it.value })
    }

    /** Adds links to a group, dropping ones already saved there. Returns how many were added. */
    fun exportJson(): String = json.encodeToString(Snapshot(profiles.value, subs.value, settings.value, warp.value, usage.value, manifest.value))
    fun importJson(t: String) {
        val s = json.decodeFromString<Snapshot>(t)
        profiles.value = s.profiles; subs.value = s.subs; settings.value = s.settings; warp.value = s.warp; manifest.value = s.manifest; save()
    }
    fun updateManifest(m: Manifest) { manifest.value = m; save() }

    fun addLinks(pairs: List<Pair<String, Node>>, group: String, source: String = ""): Int {
        var added = 0
        updateProfiles { cur ->
            val keys = cur.filter { it.group == group }.mapNotNull { it.node()?.key }.toHashSet()
            val fresh = pairs.filter { keys.add(it.second.key) }.map { (l, n) ->
                Profile(name = Extractor.cleanName(n.name), link = l, group = group, protocol = n.protocol.label, country = Extractor.flagCountry(n.name) ?: "", source = source)
            }
            added = fresh.size
            cur + fresh
        }
        return added
    }
}

const val DEFAULT_MANIFEST = "https://raw.githubusercontent.com/samnetapp/SamNet/main/manifest.json"
const val REPO_URL = "https://github.com/samnetapp/SamNet"
