package io.nekohasekai.sagernet.outbound.config

import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.QtStrings
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.link.Hosts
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
    const val DNS_ECH_PREFIX = "dns-ech"

    const val DNS_IN = "dns-in"
    const val MIXED_IN = "mixed-in"
    const val TUN_IN = "tun-in"

    const val MAIN_CHAIN_PREFIX = "config"
    const val ROUTE_CHAIN_PREFIX = "route"
    const val TEST_CHAIN_PREFIX = "proxy"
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

    /**
     * The validated custom `dns_object` of this build (null for a test build, an empty setting, or generated DNS).
     * Chains read it to omit dns-ech servers and resolver references the custom object does not define.
     */
    var customDnsObject: JsonObject? = null

    /**
     * The DNS server tag outbound/route domain resolution points at. Usually [Tags.DNS_DIRECT]; when a custom
     * `dns_object` replaces the DNS section, it is the matching `dns-direct` server in that object or its first
     * tagged server, and empty when the object declares none (so no resolver reference dangles).
     */
    var defaultDnsServerTag: String = Tags.DNS_DIRECT

    val failed: Boolean get() = error.isNotEmpty()

    /** collectEchQueryName (generate_chain.cpp): records the dns-ech server the hop's ECH resolver needs, if it has one. */
    fun collectEchQueryName(hop: Outbound) {
        val resolver = hopEchResolver(hop)
        if (resolver.isNotEmpty()) echResolvers[echResolverTag(resolver)] = resolver
    }
}
