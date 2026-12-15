package io.nekohasekai.sagernet.outbound.link

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.outbound.QtStrings
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonNull
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.json.jsonObjectOf
import io.nekohasekai.sagernet.validation.ParseDiag
import io.nekohasekai.sagernet.validation.vtr

/** XrayOnlyLinkLayer (utils.h): the finalmask layer Xray would apply to the link's traffic; Quic also reads quicParams. */
enum class XrayOnlyLinkLayer { Tcp, Udp, Quic }

/** [finalmask] is the link's fm/finalmask object after upgradeXrayFinalmask, empty when absent or unreadable. */
class XrayOnlyLinkResult(@JvmField val usable: Boolean, @JvmField val finalmask: JsonObject)

private enum class XrayMaskEffect { None, Dropped, Needed, Unknown }

/** xrayLinkMaskEffect (utils.cpp): Xray's tcpmaskLoader and udpmaskLoader (infra/conf/transport_finalmask.go). */
private fun xrayLinkMaskEffect(type: String, udp: Boolean): XrayMaskEffect {
    // filter screens inbound sources, so a client never applies it.
    if (type == "filter") return XrayMaskEffect.None
    val dropped = if (udp) listOf("noise", "udphop") else listOf("fragment")
    val needed = if (udp) {
        listOf("header-custom", "mkcp-legacy", "salamander", "sudoku", "xdns", "xicmp", "realm")
    } else {
        listOf("header-custom", "proxy-protocol", "sudoku", "xmc")
    }
    return when (type) {
        in dropped -> XrayMaskEffect.Dropped
        in needed -> XrayMaskEffect.Needed
        else -> XrayMaskEffect.Unknown
    }
}

/**
 * ReportXrayOnlyLinkKeys (utils.cpp): for a link sing-box runs, warns for each Xray-only key it drops (fm/finalmask
 * masks on this layer, quicParams, vcn) and reports an error, with usable false, for a mask the server needs. Names in
 * [handled] (mask types, "quicParams", "vcn") are skipped: the caller maps them itself from the result's finalmask.
 */
fun reportXrayOnlyLinkKeys(query: LinkQuery, layer: XrayOnlyLinkLayer, handled: Collection<String> = emptyList()): XrayOnlyLinkResult {
    var usable = true
    val key = if (query.has("fm")) "fm" else "finalmask"
    var finalmask = JsonObject()
    if (query.has(key)) {
        // Mask values are mostly base64 and hex, where a bare '+' is more likely literal than a space.
        val readings = query.valueDecodings(key, false)
        var parsed = JsonInput.parse(readings.first())
        for (reading in readings.drop(1)) {
            if (parsed.value != null) break
            parsed = JsonInput.parse(reading)
        }
        when (val value = parsed.value) {
            null -> ParseDiag.warn(key, vtr(R.string.validation_link_finalmask_json, JsonInput.errorString(parsed.error)))
            is JsonObject -> {
                finalmask = value
                upgradeXrayFinalmask(finalmask)
            }
            else -> ParseDiag.warn(key, vtr(R.string.validation_link_finalmask_object))
        }
    }

    // Xray leaves the other layer's masks unused on this traffic, so they are not reported.
    val udp = layer != XrayOnlyLinkLayer.Tcp
    val layerKey = if (udp) "udp" else "tcp"
    val masks = finalmask[layerKey]
    if (masks != null && masks !== JsonNull && masks !is JsonArray) {
        ParseDiag.warn("$key.$layerKey", vtr(R.string.validation_link_finalmask_layer_list))
    }
    (masks as? JsonArray)?.forEachIndexed { i, entry ->
        val field = "$key.$layerKey[$i]"
        val type = (entry as? JsonObject)?.get("type")
        if (type !is String) {
            ParseDiag.warn(field, vtr(R.string.validation_link_finalmask_no_type))
            return@forEachIndexed
        }
        if (type in handled) return@forEachIndexed
        when (xrayLinkMaskEffect(type, udp)) {
            XrayMaskEffect.None -> {}
            XrayMaskEffect.Dropped -> ParseDiag.warn(field, vtr(R.string.validation_link_mask_dropped), type)
            XrayMaskEffect.Needed -> {
                ParseDiag.error(field, vtr(R.string.validation_link_mask_needed), type)
                usable = false
            }
            XrayMaskEffect.Unknown -> {
                ParseDiag.error(field, vtr(R.string.validation_link_mask_unknown), type)
                usable = false
            }
        }
    }

    // Go's encoding/json matches quicParams in any letter case.
    if (layer == XrayOnlyLinkLayer.Quic && "quicParams" !in handled) {
        val quicParams = finalmask.sortedKeys().any { it.equals("quicParams", ignoreCase = true) && finalmask[it] !== JsonNull }
        if (quicParams) ParseDiag.warn("$key.quicParams", vtr(R.string.validation_link_quic_params_dropped))
    }

    if ("vcn" !in handled) {
        val names = QtStrings.trimmed(query.valueFully("vcn"))
        if (names.isNotEmpty()) ParseDiag.warn("vcn", vtr(R.string.validation_link_vcn_ignored), names)
    }
    return XrayOnlyLinkResult(usable, finalmask)
}

/** The finalmask upgrade used by reportXrayOnlyLinkKeys (moved here from the removed XrayStreamSetting.kt). */

fun xrayLower(text: String): String {
    val out = StringBuilder(text.length)
    for (c in text) {
        out.append(
            when {
                c in 'A'..'Z' -> c + 32
                c.code == 0x0130 -> 'i'
                c.code == 0x212A -> 'k'
                else -> c
            },
        )
    }
    return out.toString()
}

internal class XrayNode(@JvmField val obj: JsonObject, @JvmField val at: String)

internal fun xrayRoot(obj: JsonObject, at: String = ""): List<XrayNode> = listOf(XrayNode(obj, at))

// Every key Xray's case-folding decoder reads as name, in QJsonObject order.
internal fun xrayKeysNamed(o: JsonObject, name: String): List<String> = o.sortedKeys().filter { it.equals(name, ignoreCase = true) }

internal fun xrayRemoveNamed(o: JsonObject, name: String): Boolean {
    val keys = xrayKeysNamed(o, name)
    for (key in keys) o.remove(key)
    return keys.isNotEmpty()
}

internal fun xrayUnset(value: Any?): Boolean = value == null || value === JsonNull

// dialerProxy names an outbound of the source config, and domainStrategy would outrank the core's resolver; Xray folds case.

internal fun xrayValue(obj: JsonObject, name: String, pointer: Boolean): Any? = xrayLast(xrayRoot(obj), name, pointer).first

private fun xrayArrayOf(items: List<Any>): JsonArray = JsonArray().also { array -> items.forEach { array.add(it) } }

internal fun xrayMaskType(mask: Any?): String = xrayLower(xrayValue(mask as? JsonObject ?: JsonObject(), "type", false) as? String ?: "")

// Go reads a mask's keys case-insensitively, and LoadWithID lower-cases its type.
private fun xrayCanonicalMask(mask: JsonObject): Boolean {
    val original = mask.copy()
    val type = xrayValue(mask, "type", false)
    val settings = xrayValue(mask, "settings", true)
    xrayRemoveNamed(mask, "type")
    xrayRemoveNamed(mask, "settings")
    if (type != null) mask["type"] = if (type is String) xrayLower(type) else type
    if (!xrayUnset(settings)) mask["settings"] = settings
    return mask != original
}

private val XRAY_MKCP_HEADERS = listOf("dns", "dtls", "srtp", "utp", "wechat", "wireguard")

// Xray 26.5.29 folded these into mkcp-legacy and dropped the names; null leaves the mask as it is. An empty AES password has no mkcp-legacy form.
private fun xrayUpgradeMkcpMask(mask: JsonObject): JsonObject? {
    val type = mask.string("type")
    val settings = mask.obj("settings")
    val legacy = JsonObject()
    if (type == "mkcp-aes128gcm") {
        val password = xrayValue(settings, "password", false) as? String ?: ""
        if (password.isEmpty()) return null
        legacy["value"] = password
    } else if (type.startsWith("header-") && type.substring(7) in XRAY_MKCP_HEADERS) {
        legacy["header"] = type.substring(7)
        val domain = xrayValue(settings, "domain", false) as? String ?: ""
        if (type == "header-dns" && domain.isNotEmpty()) legacy["value"] = domain
    } else if (type != "mkcp-original") {
        return null
    }
    val upgraded = jsonObjectOf("type" to "mkcp-legacy")
    if (legacy.isNotEmpty()) upgraded["settings"] = legacy
    return upgraded
}


private val XRAY_LEGACY_XDNS_TYPES = mapOf("" to 16, "txt" to 16, "a" to 1, "aaaa" to 28)

// The "name[:txt|a|aaaa]" spec of the pre-26.9.30 xdns lists, which always queried with a 1232-byte EDNS0 payload.
private fun xrayLegacyXdnsDomain(spec: String): JsonObject? {
    var name = spec.trim()
    var method = ""
    val colon = name.lastIndexOf(':')
    if (colon >= 0) {
        method = name.substring(colon + 1).lowercase()
        name = name.substring(0, colon)
    }
    name = name.trimStart('.').trimEnd('.')
    val type = XRAY_LEGACY_XDNS_TYPES[method]
    if (name.isEmpty() || type == null) return null
    return jsonObjectOf("names" to JsonArray.of(name), "types" to JsonArray.of(type), "edns0" to 1232)
}

// 3x-ui's maskcompat.UpgradeLegacyXdns: Xray 26.10.5 refuses the string lists and silently ignores 26.9.30's objects.

private fun xrayUpgradeXdnsSettings(settings: JsonObject): Boolean {
    val rawDomains = settings.array("domains")
    val rawResolvers = settings.array("resolvers")
    fun legacyDomain(v: Any) = v is String || (v is JsonObject && v.contains("name"))
    fun legacyResolver(v: Any) = v is String || (v is JsonObject && !v.contains("addrs"))
    if (rawDomains.none { legacyDomain(it) } && rawResolvers.none { legacyResolver(it) }) return false

    val domains = JsonArray()
    val listed = HashSet<String>()
    fun addDomain(domain: JsonObject) {
        for (name in domain.array("names")) if (name is String) listed.add(xrayLower(name))
        domains.add(domain)
    }
    fun addLegacyDomain(domain: JsonObject) {
        if (xrayLower(domain.array("names").firstOrNull() as? String ?: "") !in listed) addDomain(domain)
    }
    for (entry in rawDomains) {
        if (entry is JsonObject) {
            val domain = entry.copy()
            if (domain.contains("name")) {
                val name = (domain.remove("name") as? String ?: "").trim()
                val names = domain.array("names")
                domain["names"] = if (name.isNotEmpty() && name !in names) xrayArrayOf(listOf<Any>(name) + names) else names
            }
            addDomain(domain)
        } else if (entry is String) {
            xrayLegacyXdnsDomain(entry)?.let { addLegacyDomain(it) }
        }
    }
    val resolvers = JsonArray()
    for (entry in rawResolvers) {
        if (entry is String) {
            val cut = entry.indexOf("+udp://")
            val addr = if (cut < 0) "" else entry.substring(cut + 7).trim()
            if (addr.isEmpty()) continue
            val domain = xrayLegacyXdnsDomain(entry.substring(0, cut)) ?: continue
            addLegacyDomain(domain)
            resolvers.add(jsonObjectOf("addrs" to JsonArray.of("udp://$addr")))
        } else if (entry is JsonObject && legacyResolver(entry)) {
            val kind = (entry["type"] as? String ?: "").trim().lowercase()
            val addr = (entry.obj("settings")["addr"] as? String ?: "").trim()
            if ((kind == "udp" || kind == "tcp") && addr.isNotEmpty()) resolvers.add(jsonObjectOf("addrs" to JsonArray.of("$kind://$addr")))
        } else {
            resolvers.add(entry)
        }
    }
    settings["domains"] = domains
    if (resolvers.isEmpty()) settings.remove("resolvers") else settings["resolvers"] = resolvers
    return true
}

fun upgradeXrayFinalmask(finalmask: JsonObject): Boolean {
    var changed = false
    for (layer in listOf("tcp", "udp")) {
        val keys = xrayKeysNamed(finalmask, layer)
        if (keys.isEmpty()) continue
        if (keys != listOf(layer)) {
            val value = xrayValue(finalmask, layer, true)
            xrayRemoveNamed(finalmask, layer)
            if (!xrayUnset(value)) finalmask[layer] = value
            changed = true
        }
        val masks = finalmask[layer] as? JsonArray ?: continue
        var edited = false
        val upgraded = masks.map { entry ->
            if (entry !is JsonObject) return@map entry
            var mask = entry.copy()
            var maskChanged = xrayCanonicalMask(mask)
            if (layer == "udp") {
                xrayUpgradeMkcpMask(mask)?.let {
                    mask = it
                    maskChanged = true
                }
                val settings = mask["settings"]
                if (mask["type"] == "xdns" && settings is JsonObject) {
                    val copy = settings.copy()
                    if (xrayUpgradeXdnsSettings(copy)) {
                        mask["settings"] = copy
                        maskChanged = true
                    }
                }
            }
            if (!maskChanged) return@map entry
            edited = true
            mask
        }
        if (!edited) continue
        finalmask[layer] = xrayArrayOf(upgraded)
        changed = true
    }
    return changed
}

/** xrayStreamLast: the value Go keeps across spellings (a null resets only a pointer field) and its path; null when unset. */
internal fun xrayLast(nodes: List<XrayNode>, name: String, pointer: Boolean): Pair<Any?, String?> {
    var result: Any? = null
    var at: String? = null
    for (node in nodes) {
        for (key in xrayKeysNamed(node.obj, name)) {
            val value = node.obj[key]
            if (value === JsonNull && !pointer) continue
            result = value
            at = node.at + key
        }
    }
    return result to at
}
