package io.nekohasekai.sagernet.outbound.config

import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.QtStrings
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.link.Hosts
import io.nekohasekai.sagernet.outbound.types.Custom
import java.util.TreeMap

/** The tag vocabulary of generate.cpp:43-74. */
internal object Tags {
    const val PROXY = "proxy"
    const val DIRECT = "direct"
    const val WARP_BYPASS = "warp-bypass"

    const val DNS_REMOTE = "dns-remote"
    const val DNS_DIRECT = "dns-direct"
    const val DNS_LOCAL = "dns-local"
    const val DNS_FAKE = "dns-fake"
    const val DNS_HOSTS = "dns-hosts"
    const val DNS_VPN_PREFIX = "dns-vpn"
    const val DNS_ECH_PREFIX = "dns-ech"

    const val DNS_IN = "dns-in"
    const val MIXED_IN = "mixed-in"
    const val TUN_IN = "tun-in"

    const val MAIN_CHAIN_PREFIX = "config"
    const val ROUTE_CHAIN_PREFIX = "route"
    const val POOL_CHAIN_PREFIX = "pool"
    const val SELECTOR_UPSTREAM_PREFIX = "upstream"
    const val CHAIN_SELECTOR = "auto-selector"
    const val TEST_CHAIN_PREFIX = "proxy"
    const val BRIDGE_PREFIX = "bridge"
}

/** hopTag (generate.cpp:76). */
internal fun hopTag(prefix: String, index: Int): String = "$prefix-$index"

/** dnsRoleTags (generate.cpp): the server tags of a DNS role, the lead keeping the plain tag that resolvers pin. */
internal fun dnsRoleTags(lead: String, count: Int): List<String> = List(count) { if (it == 0) lead else hopTag(lead, it) }

/** DnsRace (generate.cpp): a role tag (dns-remote, dns-direct) -> its servers, lead first, and the race groups emitted. */
internal class DnsRace {
    val members = HashMap<String, List<String>>()
    var groups = 0
}

/**
 * bridgeTagFor (generate.cpp): the sing-box inbound a chain bridge [idx] lands on. Pool members bridging
 * into one shared upstream repeat its ingress tag, so a repeat takes the count of the ones before it as a suffix.
 */
internal fun bridgeTagFor(singIngressTags: List<String>, idx: Int): String {
    val ingress = singIngressTags[idx]
    val repeats = (0 until idx).count { singIngressTags[it] == ingress }
    val tag = "${Tags.BRIDGE_PREFIX}-$ingress"
    return if (repeats == 0) tag else "$tag-$repeats"
}

/** coreBridgeConfig (generate.cpp:173-178). */
internal class BridgeConfig(
    val needed: Boolean = false,
    val port: Int = -1,
    val auth: String = "",
    val host: String = "127.0.0.1",
)

/**
 * One resolved hop of a chain: the stored profile's outbound, or a synthetic one the generator created (the socks
 * hop into a bridge inbound, generate.cpp:1502-1508, with id -1).
 */
internal class Hop(val id: Long, val outbound: Outbound)

/** DomainSelectors (generate.cpp:85-95): the prefixed selector lists of one DNS routing target. */
internal class DomainSelectors {
    val ruleSets = JsonArray()
    val domains = JsonArray()
    val suffixes = JsonArray()
    val keywords = JsonArray()
    val regexes = JsonArray()

    fun hasInlineConditions(): Boolean =
        domains.isNotEmpty() || suffixes.isNotEmpty() || keywords.isNotEmpty() || regexes.isNotEmpty()
}

/**
 * RouteOutboundGroup (generate.cpp): a route outbound's hops wrapped in the landing / front proxy of [group], the
 * route outbound's own group, which a deleted hop then names.
 */
internal class RouteOutboundGroup(val hopIds: List<Long>, val group: ChainGroup?)

/**
 * BuildPrerequisites (generate.cpp:137-171) as far as Android generates them: no DNS-server hijack selectors, no
 * auxiliary endpoints and no address sets. Test builds leave it empty.
 */
internal class Prerequisites {
    var needDirectDnsRules = false
    val directDns = DomainSelectors()
    var needProxyDnsRules = false
    val proxyDns = DomainSelectors()

    /** The direct / proxy rules that depend on the network, in rule order: (DNS server tag, network conditions, sites). */
    val conditionalDns = ArrayList<Triple<String, JsonObject, DomainSelectors>>()

    /** The `ip:` values of the route -> direct rules; they bypass the tun only with enable_tun_routing. */
    val directIpCidrs = ArrayList<String>()

    /** vpn_private_ranges minus every range a non-direct rule takes away from direct (#1741). */
    val bypassedPrivateRanges = ArrayList<String>()

    /** -1 proxy, -2 direct, -5 warp-bypass (proxy without WARP) and every route outbound profile id -> its `route-<n>` tag. */
    val outboundMap = HashMap<Long, String>()

    /** One hop list per route outbound, exit first. */
    val routeOutboundGroups = ArrayList<RouteOutboundGroup>()

    /** route.rule_set: tag -> download URL, first-seen order. */
    val ruleSets = LinkedHashMap<String, String>()
}

/**
 * hopEchResolver (generate_chain.cpp): the resolver a hop's ECH fetches its config list through, "" without one; one
 * [DnsServers.parseDnsAddress] refuses, or a dhcp one, counts as unset.
 */
internal fun hopEchResolver(hop: Outbound): String {
    if (!hop.hasTls()) return ""
    val tls = hop.getTls()
    if (!tls.enabled || !tls.ech.enabled) return ""
    if (tls.ech.config.isNotEmpty() || tls.ech.config_path.isNotEmpty()) return ""
    val resolver = QtStrings.trimmed(tls.ech.resolver)
    val parsed = DnsServers.parseDnsAddress(resolver).address ?: return ""
    return if (parsed.type == "dhcp") "" else resolver
}

/** The per-build state of generate.cpp:180-207 that the sections share; [ports] takes every bridge port reserved. */
internal class BuildState(val forTest: Boolean, val ports: PortLease) {
    val prerequisites = Prerequisites()

    var error = ""
    val outbounds = JsonArray()
    val endpoints = JsonArray()
    val singIngressTags = ArrayList<String>()

    /** dns-ech server tag -> the resolver a hop's ECH fetches its config list through, key-sorted like the desktop's QMap. */
    val echResolvers = TreeMap<String, String>()

    // BuildConfigResult (generate.h:35-51)
    val coreConfig = JsonObject()
    var tunIPv4Cidr: String? = null
    val routeRuleOrigins = ArrayList<RouteRuleOrigin>()

    val failed: Boolean get() = error.isNotEmpty()

    /** collectEchQueryName (generate_chain.cpp): records the dns-ech server the hop's ECH resolver needs, if it has one. */
    fun collectEchQueryName(hop: Outbound) {
        val resolver = hopEchResolver(hop)
        if (resolver.isNotEmpty()) echResolvers[echResolverTag(resolver)] = resolver
    }

    /** bridgeIngressMismatch (generate.cpp:209-213): no bridges remain. */
    fun bridgeIngressMismatch(): String = ""
}
