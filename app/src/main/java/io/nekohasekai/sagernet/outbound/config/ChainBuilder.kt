package io.nekohasekai.sagernet.outbound.config

import io.nekohasekai.sagernet.outbound.BuildContext
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.json.jsonObjectOf
import io.nekohasekai.sagernet.outbound.types.Custom
import io.nekohasekai.sagernet.outbound.types.Socks

/** ChainBuildRequest (generate.cpp:1413-1428). */
internal class ChainRequest(
    /** Exit first: index 0 is the hop whose address the traffic leaves from (unwrapChain, :1296-1308). */
    val hopIds: List<Long>,
    val prefix: String,
    val includeProxy: Boolean = false,
    val link: Boolean = true,
    val startSuffix: Int = 0,
    /** Hop 0 is the WARP hop: it becomes `proxy` dialing through hop 1, which becomes `warp-bypass`. */
    val warpWrap: Boolean = false,
    val origin: HopOrigin = HopOrigin.NONE,
    /** The directly dialed hop detours here instead. */
    val tailDetour: String = "",
    val tailResolvesViaDns: Boolean = false,
)

/** A group whose landing / front proxy a chain carries, by name. */
internal class ChainGroup(val name: String, val landingProxyId: Long, val frontProxyId: Long)

/**
 * Where the hop ids of a chain come from, for missingHopError (generate.cpp): the profile being built (the desktop's
 * BuildContext::ent) and the groups whose landing / front proxy the chain carries.
 */
internal class HopOrigin(val profile: Outbound? = null, val groups: List<ChainGroup> = emptyList()) {
    companion object {
        val NONE = HopOrigin()
    }
}

/** hopChainOptions (generate.cpp:1310-1319) without the auxiliary-endpoint members. */
internal class HopChainOptions(
    val prefix: String,
    val includeProxy: Boolean = false,
    val link: Boolean = true,
    val startSuffix: Int = 0,
    val markIngress: Boolean = false,
    val warpWrap: Boolean = false,
    /** The last hop's detour, an outbound built outside this chain. */
    val tailDetour: String = "",
    val tailResolvesViaDns: Boolean = false,
)

/** memberBridges (generate.cpp:1563-1574): no loopback bridges remain without a second core. */
internal class MemberBridges {
    val count: Int get() = 0
}

/** The endpoint types whose switch (the key) opens a TUN device of their own, as the pinned core's options name it. */
private val SYSTEM_STACK_ENDPOINTS = mapOf(
    "masque" to "system", "masque-client" to "system", "masque-server" to "system", "tailscale" to "system_interface",
)

/** chainScan (generate.cpp:1204-1213). */
private class ChainScan {
    var hopCount = 0
    var extraCoreCount = 0
    var extraCoreIdx = -1
    var hasCustomFullConfig = false
}

/** socksBridgeInbound (generate.cpp:340-351): the sing-box side of a chain bridge. */
internal fun socksBridgeInbound(tag: String, bridge: BridgeConfig): JsonObject = jsonObjectOf(
    "type" to "socks",
    "tag" to tag,
    "listen" to bridge.host,
    "listen_port" to bridge.port,
    "users" to JsonArray.of(jsonObjectOf("username" to bridge.auth, "password" to bridge.auth)),
)

/**
 * The hop-list machinery of generate.cpp:1204-1600: the sing-box chain builder and the built-in WARP hop
 * ([warp], resolved for [WarpHop.PROFILE_ID]).
 * Auxiliary VPN endpoints are not generated on Android.
 */
internal class ChainBuilder(
    private val profiles: ProfileProvider,
    private val ctx: BuildContext,
    private val state: BuildState,
    private val warp: Outbound? = null,
) {
    /** bridgesFor (:1576-1592): no bridges without a second core. */
    fun bridgesFor(hopIds: List<Long>, tailIntoSing: Boolean = false): MemberBridges = MemberBridges()
    /** fitsBeforeUpstream (generate.cpp): extra-core and full-config hops never fit. */
    fun fitsBeforeUpstream(hopIds: List<Long>): Boolean {
        for (id in hopIds) {
            val hop = profiles.get(id) ?: return false
            if (hop.isExtraCore()) return false
        }
        return true
    }
    /** unwrapChain (:1296-1308): the hop ids exit first, i.e. the stored in -> out list reversed. */
    fun unwrapChain(id: Long): List<Long> {
        val outbound = profiles.get(id) ?: return emptyList()
        if (outbound.type == "chain") return TypeAccess.chainHops(outbound).asReversed()
        return listOf(id)
    }

    // chainScanError (:1215-1235)
    private fun chainScanError(scan: ChainScan): String {
        if (scan.hasCustomFullConfig)
            return "Custom full config profiles cannot be used in a chain; only custom outbound profiles are chainable"
        if (scan.extraCoreCount > 1)
            return "Only one extra-core profile is allowed in a chain"
        // The last hop is the entry side: an extra core's socks server must be dialed directly, nothing runs after it.
        if (scan.extraCoreCount == 1 && scan.hopCount > 1 && scan.extraCoreIdx != scan.hopCount - 1)
            return "Extra-core profiles can only be the final hop in a chain (top of the chain editor)"
        return ""
    }

    // missingHopError: names the setting that still points at a deleted profile, so the user knows what to amend.
    fun missingHopError(id: Long, origin: HopOrigin): String {
        val profile = origin.profile
        if (profile != null && profile.type == "chain" && id in TypeAccess.chainHops(profile)) {
            return "Chain \"${profile.name}\" has a hop (profile id $id) that no longer exists, edit the chain to remove it"
        }
        for (group in origin.groups) {
            if (group.frontProxyId == id) return "Group \"${group.name}\" has a front proxy that has been deleted."
            if (group.landingProxyId == id) return "Group \"${group.name}\" has a landing proxy that has been deleted."
        }
        return "A proxy in the chain can no longer be found."
    }

    /**
     * entIDListtoEntList (:1237-1294): resolves the hops exit-first.
     */
    private fun resolveHops(hopIds: List<Long>, hops: MutableList<Hop>, origin: HopOrigin): String {
        val scan = ChainScan()
        for (id in hopIds) {
            if (id == WarpHop.PROFILE_ID) {
                val warpHop = warp ?: return missingHopError(id, origin)
                hops.add(Hop(id, warpHop))
                continue
            }
            val outbound = profiles.get(id) ?: return missingHopError(id, origin)
            if (outbound.invalid) return "Profile $id has a type this build cannot use: ${outbound.type}"
            if (outbound.type == "chain") return "Chain in Chain is not allowed"
            if (outbound.isExtraCore()) {
                scan.extraCoreCount++
                scan.extraCoreIdx = hops.size
            }
            if (TypeAccess.isCustomFullConfig(outbound)) scan.hasCustomFullConfig = true
            hops.add(Hop(id, outbound))
        }
        scan.hopCount = hops.size
        return chainScanError(scan)
    }

    /**
     * Stands in for the desktop's IsValid (generate.cpp:2408-2525) before a test candidate is built: the hop walk
     * and every hop's Build() run once, and the first error is the reason to skip the candidate.
     */
    fun candidateError(hopIds: List<Long>, origin: HopOrigin = HopOrigin.NONE): String {
        val hops = ArrayList<Hop>()
        val scanError = resolveHops(hopIds, hops, origin)
        if (scanError.isNotEmpty()) return scanError
        if (hops.isEmpty()) return "The profile has no hops"
        for (hop in hops) {
            val result = hop.outbound.buildChecked(ctx)
            if (!result.ok) return result.error
        }
        return ""
    }

    /**
     * buildOutboundChain (:1430-1560). Returns the ingress tag (the hop the rules name) and reports failures through
     * [BuildState.error].
     *
     * All hops are sing-box hops now; the chain links them with detour.
     */
    fun buildOutboundChain(req: ChainRequest): String {
        val ingressTag = if (req.includeProxy) Tags.PROXY else hopTag(req.prefix, req.startSuffix)

        val hops = ArrayList<Hop>()
        val scanError = resolveHops(req.hopIds, hops, req.origin)
        if (scanError.isNotEmpty()) {
            state.error = scanError
            return ingressTag
        }

        val opts = HopChainOptions(
            req.prefix, req.includeProxy, req.link, req.startSuffix, markIngress = true, warpWrap = req.warpWrap,
            tailDetour = req.tailDetour, tailResolvesViaDns = req.tailResolvesViaDns,
        )
        if (hops.isNotEmpty()) {
            buildSingboxChain(hops, opts)
            if (state.failed) return ingressTag
        }
        return ingressTag
    }

    /** resolvesHostnamesViaDnsRules (generate.cpp): endpoints and plain SOCKS4, whose server cannot resolve names (SOCKS4a can). */
    fun resolvesHostnamesViaDnsRules(outbound: Outbound): Boolean =
        outbound.isEndpoint() || TypeAccess.asSocks(outbound)?.let { it.version == 4 && !it.socks4a } == true

    /**
     * buildSingboxChain (:1321-1369). Hop idx gets `<prefix>-<startSuffix+idx>` (idx 0 is `proxy` for the main
     * chain) and, when linked, `detour` to the next tag: the exit is dialed through the next hop, and so on until the
     * entry hop, which is dialed directly. Under [HopChainOptions.warpWrap] idx 0 is WARP as `proxy` and idx 1 takes
     * `warp-bypass`, the tag rules name to skip WARP.
     */
    private fun buildSingboxChain(hops: List<Hop>, opts: HopChainOptions) {
        // Off while a custom DNS object leaves out the dns-ech servers.
        val echResolverServers = !customDnsObject(ctx, state)
        for (idx in hops.indices) {
            var tag = hopTag(opts.prefix, opts.startSuffix + idx)
            val nextTag = if (idx < hops.size - 1) hopTag(opts.prefix, opts.startSuffix + idx + 1) else ""
            if (opts.includeProxy && idx == 0) tag = Tags.PROXY
            if (opts.warpWrap && idx == 1) tag = Tags.WARP_BYPASS
            if (opts.markIngress && idx == 0) state.singIngressTags.add(tag)
            val hop = hops[idx]
            val result = hop.outbound.buildChecked(ctx)
            if (!result.ok) {
                state.error += result.error
                return
            }
            val obj = result.json
            // A system interface needs a TUN only the VpnService may open; the userspace stack runs the same endpoint.
            if (TypeAccess.asCustom(hop.outbound) != null) SYSTEM_STACK_ENDPOINTS[obj.string("type")]?.let { obj.remove(it) }
            obj["tag"] = tag
            // ECH fetches its config list through this key alone; the dns-ech server is direct and rule-free, so it also serves the realm and detour cases below.
            val echResolver = if (echResolverServers) hopEchResolver(hop.outbound) else ""
            if (echResolver.isNotEmpty()) {
                val echTag = echResolverTag(echResolver)
                state.echResolvers[echTag] = echResolver
                obj["domain_resolver"] = directDomainResolver(ctx).also { it["server"] = echTag }
            }
            // Realm reads its STUN resolver off this key only; without it the hosts go through DNS rules (:1356-1358).
            if (TypeAccess.realmActive(hop.outbound) && !obj.contains("domain_resolver")) {
                obj["domain_resolver"] = jsonObjectOf("server" to Tags.DNS_DIRECT)
            }
            val tail = nextTag.isEmpty() && opts.tailDetour.isNotEmpty()
            if (nextTag.isNotEmpty() && opts.link) obj["detour"] = nextTag
            if (tail) obj["detour"] = opts.tailDetour
            if (opts.warpWrap && idx == 0) obj["detour"] = Tags.WARP_BYPASS
            // A detour gets the server hostname unresolved; endpoints look it up via DNS rules, which end at dns-remote over the proxy.
            val detourResolvesViaDns = if (tail) opts.tailResolvesViaDns
            else nextTag.isNotEmpty() && opts.link && resolvesHostnamesViaDnsRules(hops[idx + 1].outbound)
            if (detourResolvesViaDns && !hop.outbound.isEndpoint() && !obj.contains("domain_resolver")) {
                obj["domain_resolver"] = directDomainResolver(ctx)
            }
            if (hop.outbound.isEndpoint()) state.endpoints.add(obj) else state.outbounds.add(obj)
        }
    }

}
