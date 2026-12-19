package io.nekohasekai.sagernet.outbound.config

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.outbound.BuildContext
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.OutboundChecks
import io.nekohasekai.sagernet.outbound.QtStrings
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.json.JsonValues
import io.nekohasekai.sagernet.outbound.json.jsonObjectOf
import io.nekohasekai.sagernet.outbound.types.Chain
import io.nekohasekai.sagernet.outbound.types.customFullConfigJsonError
import io.nekohasekai.sagernet.route.OutboundIds
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.route.RouteRule
import io.nekohasekai.sagernet.route.RuleSets
import io.nekohasekai.sagernet.route.RuleType
import io.nekohasekai.sagernet.validation.Empty
import io.nekohasekai.sagernet.validation.Family
import io.nekohasekai.sagernet.validation.Validation
import io.nekohasekai.sagernet.validation.vtr

/**
 * The desktop's config generator (src/configs/generate.cpp) for the Android app: [build] is BuildSingBoxConfig
 * (:2319-2395) for one selected profile under the route profile of [routing], [buildTest] is BuildTestConfig
 * (:2544-2693) for a batch of URL-test candidates. Sections are emitted in the desktop's order and serialised
 * compact with sorted keys, so a config matches the desktop's byte for byte wherever the inputs match.
 *
 * Not generated on Android (desktop-only or out of scope): raw route profiles, the `hijack` / `hijack-dns`
 * inbounds, route_exclude_address_set, TLS spoof, extra cores, auxiliary VPN endpoints, the L3 bridge and
 * Tailscale profiles.
 */
class ConfigGenerator @JvmOverloads constructor(
    private val profiles: ProfileProvider,
    private val settings: GeneratorSettings,
    private val buildContext: BuildContext = BuildContext.DEFAULT,
    private val routing: RoutingInput = RoutingInput.DEFAULT,
) {

    /**
     * The config for the started profile [profileId]; [landingProxyId] becomes the exit and [frontProxyId] the
     * entry of the main chain when > 0 (the landing / front proxy of its group [groupId], generate.cpp:1815-1832). An
     * auto-selector also builds each member with the landing / front proxy of the tracked group it came from, the one
     * its plan checked it against. The bridge ports go to [ports], which the box running the config closes; without one
     * they are leased for the build only. [groupName] names the group when its landing / front proxy is gone.
     */
    @JvmOverloads
    fun build(
        profileId: Long, landingProxyId: Long = -1, frontProxyId: Long = -1, ports: PortLease? = null, groupName: String = "",
        groupId: Long = -1,
    ): GeneratedConfig {
        val lease = ports ?: PortLease()
        try {
            return buildLeased(profileId, landingProxyId, frontProxyId, lease, groupName, groupId)
        } finally {
            if (ports == null) lease.close()
        }
    }

    private fun buildLeased(
        profileId: Long, landingProxyId: Long, frontProxyId: Long, ports: PortLease, groupName: String, groupId: Long,
    ): GeneratedConfig {
        val reads = RecordingProfiles(profiles)
        val profile = reads.get(profileId) ?: return GeneratedConfig.failure("Profile $profileId does not exist")
        if (profile.invalid) return GeneratedConfig.failure("Profile $profileId has a type this build cannot use: ${profile.type}")
        // A custom full config is the whole core config (:2320-2350), never wrapped in WARP.
        val custom = TypeAccess.asCustom(profile)
        if (custom != null && custom.isFullConfig()) {
            customFullConfigJsonError(custom.config).takeIf { it.isNotEmpty() }?.let {
                return GeneratedConfig.failure(it)
            }
            val core = custom.configObject()
            if (core.isEmpty()) return GeneratedConfig.failure("Custom full config is not a valid JSON object")
            return GeneratedConfig(
                coreConfig = core.toCompact(),
                outboundTags = emptyList(),
                tagToProfileId = emptyMap(),
                fullConfigs = emptyMap(),
                skipped = emptyMap(),
                tunIPv4Cidr = tunIPv4CidrOf(core),
                error = null,
                involvedProfileIds = reads.ids,
            )
        }
        val route = routing.profile?.let(::routeProfileForBuild)
            ?: return GeneratedConfig.failure("Routing profile does not exist, try resetting the route profile in Routing Settings")

        val state = BuildState(forTest = false, ports)
        if (!buildContext.routeOwnsDns && buildContext.useDnsObject) {
            val parsedDns = parseCustomDnsObject(settings.dnsObject)
            if (parsedDns.error.isNotEmpty()) return GeneratedConfig.failure(parsedDns.error)
            parsedDns.dns?.let { dns ->
                state.customDnsObject = dns
                state.defaultDnsServerTag = customDnsServerTag(dns)
            }
        }
        val chains = ChainBuilder(reads, buildContext, state, ExitHop.outbound(settings))
        val landing = landingProxyId
        val front = frontProxyId

        calculatePrerequisites(state, chains, reads, profile, route, landing, front)
        if (state.failed) return GeneratedConfig.failure(state.error)

        buildLogSection(state)
        buildNtpSection(state)
        buildCertificateSection(state)
        buildInboundSection(state)
        if (state.failed) return GeneratedConfig.failure(state.error)
        val origin = HopOrigin(profile, listOf(ChainGroup(groupName, landing, front)))
        buildOutboundsSection(state, chains, reads, profile, profileId, groupId, landing, front, origin)
        if (state.failed) return GeneratedConfig.failure(state.error)
        buildDnsSection(state, useDnsObj = true)
        buildRouteSection(state, route)
        if (state.failed) return GeneratedConfig.failure(state.error)
        buildExperimentalSection(state)
        buildServicesSection(state)
        return GeneratedConfig(
            coreConfig = state.coreConfig.toCompact(),
            outboundTags = emptyList(),
            tagToProfileId = emptyMap(),
            fullConfigs = emptyMap(),
            skipped = emptyMap(),
            tunIPv4Cidr = state.tunIPv4Cidr,
            error = null,
            involvedProfileIds = reads.ids,
            routeRuleOrigins = ArrayList(state.routeRuleOrigins),
            outboundNames = outboundNames(state, profile),
        )
    }

    /**
     * outboundNames (generate.cpp): the tags a route decision can name, by the profile behind them. Read through the
     * unrecorded [profiles], so naming adds nothing to involvedProfileIds.
     */
    private fun outboundNames(state: BuildState, profile: Outbound): Map<String, String> {
        val names = LinkedHashMap<String, String>()
        val exitWraps = ExitHop.wraps(settings)
        names[if (exitWraps) Tags.WARP_BYPASS else Tags.PROXY] = profile.displayName()
        if (exitWraps) names[Tags.PROXY] = ExitHop.name(settings)
        for ((id, tag) in state.prerequisites.outboundMap) {
            if (id < 0) continue
            profiles.get(id)?.let { names[tag] = it.displayName() }
        }
        return names
    }

    /**
     * The profile the build works on: a copy (the desktop copies it too, :1964) without its disabled rules, which the
     * desktop skips in every rule walk (23b5bfcb), and with the Linux-only `bypass` action turned into `route` to the
     * same outbound (D12), so it also feeds the DNS and tun lists like any route rule.
     */
    private fun routeProfileForBuild(profile: RouteProfile): RouteProfile = profile.copy().also { copy ->
        copy.rules.removeAll { it.disabled }
        for (rule in copy.rules) if (rule.action == "bypass") rule.action = "route"
    }

    /**
     * calculatePrerequisites (:542-745) minus auxiliary endpoints, the DNS-server hijack and extra cores: the exit
     * check, the route outbounds, the rule-sets, the DNS site lists and the tun exclusions.
     */
    private fun calculatePrerequisites(
        state: BuildState, chains: ChainBuilder, reads: ProfileProvider, profile: Outbound, route: RouteProfile,
        landingProxyId: Long, frontProxyId: Long,
    ) {
        val pre = state.prerequisites
        val exitRefusal = ExitHop.error(settings)
        if (exitRefusal.isNotEmpty()) {
            state.error = exitRefusal
            return
        }
        pre.outboundMap[OutboundIds.PROXY] = Tags.PROXY
        pre.outboundMap[OutboundIds.DIRECT] = Tags.DIRECT
        pre.outboundMap[OutboundIds.WARP_BYPASS] = if (ExitHop.wraps(settings)) Tags.WARP_BYPASS else Tags.PROXY

        // Route outbounds (:580-618), each profile once (D12): a chain takes as many suffixes as it has hops.
        // A positive default_outbound_id is a profile too: build its route chain and name its tag in route.final.
        val routeOutboundIds = LinkedHashSet<Long>()
        routeOutboundIds.addAll(route.usedOutboundIds())
        if (route.default_outbound_id > 0) routeOutboundIds.add(route.default_outbound_id)
        var suffix = 0
        for (id in routeOutboundIds) {
            if (id < 0) continue
            val needed = reads.get(id)
            if (needed == null) {
                state.error = "The routing profile is referencing outbounds that no longer exist, consider revising your settings"
                return
            }
            if (needed.isExtraCore() || TypeAccess.isCustomFullConfig(needed)) {
                state.error = "Outbounds used in routing profile cannot use an extra core or be a custom full config"
                return
            }
            val hopIds = ArrayList<Long>()
            if (needed.type == "chain") {
                val hops = TypeAccess.chainHops(needed)
                if (hops.isEmpty()) {
                    state.error = "Chain outbound in routing profile is empty or corrupted"
                    return
                }
                for (hopId in hops) {
                    val hop = reads.get(hopId)
                    if (hop == null) {
                        state.error = "Chain outbound in routing profile contains a missing profile"
                        return
                    }
                    if (hop.isExtraCore() || TypeAccess.isCustomFullConfig(hop) || hop.type == "chain") {
                        state.error = "Chain hops in routing profile cannot use an extra core, a custom full config, or be of type chain"
                        return
                    }
                }
                hopIds.addAll(hops.asReversed())
            } else {
                hopIds.add(id)
            }
            // Wrapped in its own group's landing / front, as when the profile is started on its own (a1d1229c).
            val group = reads.groupOf(id)
            if (group != null) {
                for (proxyId in listOf(group.landingProxyId, group.frontProxyId)) {
                    val proxy = (if (proxyId > 0) reads.get(proxyId) else null) ?: continue
                    // No extra core starts for a route chain.
                    if (proxy.isExtraCore() || TypeAccess.isCustomFullConfig(proxy)) {
                        state.error = "Group \"${group.name}\" has a front or landing proxy that uses an extra core or is a full config, so its profiles cannot be routing rule outbounds"
                        return
                    }
                }
                if (group.landingProxyId > 0) hopIds.add(0, group.landingProxyId)
                if (group.frontProxyId > 0) hopIds.add(group.frontProxyId)
            }
            pre.outboundMap[id] = hopTag(Tags.ROUTE_CHAIN_PREFIX, suffix)
            pre.routeOutboundGroups.add(
                RouteOutboundGroup(hopIds, group?.let { ChainGroup(it.name, it.landingProxyId, it.frontProxyId) }),
            )
            suffix += hopIds.size
        }

        collectRuleSets(state, route)
        if (state.failed) return

        if (settings.enableDnsRouting) {
            val directSites = route.directSites()
            parseDomainSelectors(directSites, pre.directDns)
            pre.needDirectDnsRules = directSites.isNotEmpty()
            // With a direct final DNS these need an explicit remote-DNS carve-out.
            val proxySites = route.proxySites()
            parseDomainSelectors(proxySites, pre.proxyDns)
            pre.needProxyDnsRules = proxySites.isNotEmpty()
            for (entry in route.conditionalSites()) {
                val selectors = DomainSelectors()
                parseDomainSelectors(entry.sites, selectors)
                val server = if (entry.outbound == OutboundIds.DIRECT) Tags.DNS_DIRECT else Tags.DNS_REMOTE
                pre.conditionalDns.add(Triple(server, entry.conditions, selectors))
            }
        }

        parseSelectorList(route.directIps()) { prefix, value -> if (prefix == "ip:") pre.directIpCidrs.add(value) }

        if (settings.bypassLan) {
            // sing-tun keeps an excluded range out of the tun entirely, so a rule aimed at one would never fire (#1741).
            val hijacked = route.hijackedIps(settings.privateRanges)
            for (saved in settings.privateRanges) {
                if (saved.isBlank()) continue
                val range = DnsServers.routeExcludePrefix(saved)
                if (range.isEmpty()) {
                    if (settings.vpnMode && !state.forTest) Logs.w("Skipped the Tun private range \"${saved.trim()}\": it is not a valid IP address or CIDR.")
                    continue
                }
                if (hijacked.none { Cidrs.overlap(range, it) }) pre.bypassedPrivateRanges.add(range)
            }
        }
    }

    /**
     * get_used_rule_sets resolved the way buildRuleSetArray does (:1916-1936): a .srs/.json URL downloads verbatim under
     * its hashed tag, a srslist name through the ruleset_mirror. Entries are trimmed and deduplicated by tag (the core
     * refuses a repeated tag), and an unknown name fails here instead of at core start (D12).
     */
    private fun collectRuleSets(state: BuildState, route: RouteProfile) {
        val sets = state.prerequisites.ruleSets
        val stored = storedRules()
        for ((index, rule) in route.rules.withIndex()) {
            if (rule.type == RuleType.ENDPOINT_PREFERRED_BY.id) continue
            for (raw in rule.rule_set) {
                val entry = QtStrings.trimmed(raw)
                if (entry.isEmpty()) continue
                val tag = RuleSets.tagFor(entry)
                if (sets.containsKey(tag)) continue
                if (RuleSets.isUrl(entry)) {
                    sets[tag] = entry
                    continue
                }
                val listed = if (entry == RuleSets.ADBLOCK_TAG) RuleSets.ADBLOCK_URL else routing.catalog.urlOf(entry)
                if (listed == null) {
                    val ruleName = ruleLabel(rule, stored.getOrNull(index)?.index ?: index)
                    state.error = "Unknown rule-set \"$entry\" in rule \"$ruleName\" of routing profile \"${route.name}\""
                    return
                }
                sets[tag] = RuleSets.mirrorLink(listed, settings.rulesetMirror)
            }
        }
    }

    /** The stored rules behind the build copy's, index for index: the copy only leaves out the disabled ones. */
    private fun storedRules(): List<IndexedValue<RouteRule>> = routing.profile?.rules?.withIndex()?.filter { !it.value.disabled }.orEmpty()

    /** RuleLabel (RouteProfile.cpp): a rule's name in messages, else "#" and its 1-based place in the stored profile. */
    private fun ruleLabel(rule: RouteRule, storedIndex: Int): String =
        if (QtStrings.trimmed(rule.name).isEmpty()) "#${storedIndex + 1}" else rule.name

    private fun parseDomainSelectors(items: List<String>, sink: DomainSelectors) = parseSelectorList(items) { prefix, value ->
        when (prefix) {
            "ruleset:" -> sink.ruleSets.add(value)
            "domain:" -> sink.domains.add(value)
            "suffix:" -> sink.suffixes.add(value)
            "keyword:" -> sink.keywords.add(value)
            "regex:" -> sink.regexes.add(value)
        }
    }

    /** parseSelectorList (:116-134): the first prefix a trimmed item starts with takes the trimmed rest, if any. */
    private fun parseSelectorList(items: List<String>, sink: (prefix: String, value: String) -> Unit) {
        for (raw in items) {
            val item = raw.trim()
            val prefix = SELECTOR_PREFIXES.firstOrNull { item.startsWith(it) } ?: continue
            val value = item.substring(prefix.length).trim()
            if (value.isNotEmpty()) sink(prefix, value)
        }
    }

    /**
     * One test box for every candidate at once (BuildTestConfig, :2544-2693): a candidate is a chain under the
     * prefix `proxy-<profile id>` whose ingress tag `proxy-<profile id>-0` is reported in
     * [GeneratedConfig.outboundTags]. The desktop numbers candidates per build instead; ids keep the tags of builds
     * that test at once (a failed probe's halves) apart, as the core's result buffers are process-wide. There is no
     * `proxy` tag, no inbounds except the chain bridges, no experimental or services section, and the
     * DNS falls through to dns-direct. The bridge ports go to [ports] as in [build].
     */
    @JvmOverloads
    fun buildTest(candidates: List<TestCandidate>, ports: PortLease? = null): GeneratedConfig {
        val lease = ports ?: PortLease()
        try {
            return buildTestLeased(candidates, lease)
        } finally {
            if (ports == null) lease.close()
        }
    }

    /**
     * BuildChainStepTestConfig (generate.cpp): the chain editor's unsaved [hops], top first, as synthetic chains behind
     * the group's [frontProxyId]: hop i alone (from the second hop on) and hops 0..i in sequence, then the group's
     * [landingProxyId] alone and after every hop. They take ids from -2000000 down and are built under `step-<n>`
     * without the candidate check or the group hops; a hop that fails IsValid is not probed and ends the sequence.
     */
    @JvmOverloads
    fun buildChainStepTest(hops: List<Long>, landingProxyId: Long, frontProxyId: Long, ports: PortLease? = null): ChainStepBuild {
        if (hops.isEmpty()) return ChainStepBuild(error = vtr(R.string.chain_step_no_hops))
        val front = frontProxyId.takeIf { it > 0 } ?: -1L
        val landing = landingProxyId.takeIf { it > 0 } ?: -1L
        val involved = ArrayList(hops)
        if (front > 0) involved.add(front)
        if (landing > 0) involved.add(landing)
        for (id in involved) {
            val hop = profiles.get(id) ?: return ChainStepBuild(
                error = vtr(if (id == front || id == landing) R.string.chain_step_group_proxy_missing else R.string.chain_step_hop_missing),
            )
            if (hop.isExtraCore()) return ChainStepBuild(error = vtr(R.string.chain_step_untestable))
        }
        val lease = ports ?: PortLease()
        try {
            val checker = ChainBuilder(profiles, buildContext.copy(buildingTestConfig = true), BuildState(forTest = true, lease))
            val rejected = rejectedMembers(checker, profiles, involved.distinct())
            for ((id, reason) in rejected) Logs.w("Invalid ent ${profiles.get(id)?.name.orEmpty()}: $reason")
            if (front in rejected || landing in rejected) return ChainStepBuild(error = vtr(R.string.chain_step_group_proxy_invalid))
            val invalidHops = hops.indices.filterTo(LinkedHashSet<Int>()) { hops[it] in rejected }
            val hasLanding = landing > 0

            val overrides = HashMap<Long, Outbound>()
            val probes = HashMap<Long, ChainStepProbe>()
            val candidates = ArrayList<TestCandidate>()
            var nextId = CHAIN_STEP_SYNTHETIC_ID_BASE
            fun addProbe(topFirst: List<Long>, probe: ChainStepProbe) {
                val chain = Chain()
                if (front > 0) chain.list.add(front)
                chain.list.addAll(topFirst)
                val id = nextId--
                overrides[id] = chain
                probes[id] = probe
                candidates.add(TestCandidate(id))
            }
            var pathValid = true
            for (i in hops.indices) {
                if (i in invalidHops) {
                    pathValid = false
                    continue
                }
                if (i > 0) addProbe(listOf(hops[i]), ChainStepProbe(i, alone = true))
                if (pathValid) addProbe(hops.subList(0, i + 1), ChainStepProbe(i, alone = false))
            }
            if (hasLanding) {
                addProbe(listOf(landing), ChainStepProbe(hops.size, alone = true))
                if (pathValid) addProbe(hops + landing, ChainStepProbe(hops.size, alone = false))
            }
            if (candidates.isEmpty()) return ChainStepBuild(invalidHops = invalidHops, hasLanding = hasLanding)

            val synthetic = object : ProfileProvider {
                override fun get(id: Long): Outbound? = overrides[id] ?: profiles.get(id)

                override fun groupOf(id: Long): ProfileGroup? = profiles.groupOf(id)
            }
            val build = ConfigGenerator(
                profiles = synthetic, settings = settings, buildContext = buildContext, routing = routing,
            ).buildTestLeased(candidates, lease, TestBuildOptions(chainPrefix = "step", validate = false))
            if (!build.ok) return ChainStepBuild(error = build.error.orEmpty(), invalidHops = invalidHops, hasLanding = hasLanding)
            val tagToProbe = LinkedHashMap<String, ChainStepProbe>()
            for ((tag, id) in build.tagToProfileId) {
                probes[id]?.let { tagToProbe[tag] = it }
            }
            return ChainStepBuild("", build, tagToProbe, invalidHops, hasLanding)
        } finally {
            if (ports == null) lease.close()
        }
    }

    private fun buildTestLeased(
        candidates: List<TestCandidate>, ports: PortLease, options: TestBuildOptions = TestBuildOptions.DEFAULT,
    ): GeneratedConfig {
        val ctx = buildContext.copy(buildingTestConfig = true)
        val state = BuildState(forTest = true, ports)
        val chains = ChainBuilder(profiles, ctx, state)
        // The DNS section comes before the chains here, so their dns-ech servers are collected up front (generate_test.cpp).
        for (candidate in candidates) {
            for (hopId in chains.unwrapChain(candidate.id)) profiles.get(hopId)?.let { state.collectEchQueryName(it) }
        }
        buildDnsSection(state, useDnsObj = false)
        buildLogSection(state)
        buildCertificateSection(state)
        buildNtpSection(state)

        val outboundTags = ArrayList<String>()
        val tagToProfileId = LinkedHashMap<String, Long>()
        val fullConfigs = LinkedHashMap<Long, String>()
        val skipped = LinkedHashMap<Long, String>()

        // A repeated candidate would repeat its id-derived tags.
        val resolved = candidates.distinctBy { it.id }.map { it to profiles.get(it.id) }
        var suffix = 1

        for ((candidate, outbound) in resolved) {
            val id = candidate.id
            if (outbound == null) {
                skipped[id] = "Profile does not exist"
                continue
            }
            val skipReason = classifyTestCandidate(outbound)
            if (skipReason != null) {
                skipped[id] = skipReason
                continue
            }
            if (outbound.invalid) {
                skipped[id] = "Unsupported profile type: ${outbound.type}"
                continue
            }
            val customCandidate = TypeAccess.asCustom(outbound)
            if (customCandidate != null && customCandidate.isFullConfig()) {
                val error = customFullConfigJsonError(customCandidate.config)
                if (error.isNotEmpty()) {
                    skipped[id] = error
                    continue
                }
                // Passed through as its own config with the inbounds emptied (:2606-2612).
                val obj = customCandidate.configObject()
                obj["inbounds"] = JsonArray()
                fullConfigs[id] = obj.toCompact()
                continue
            }
            val hopIds = ArrayList<Long>()
            if (candidate.landingProxyId > 0) hopIds.add(candidate.landingProxyId)
            hopIds.addAll(chains.unwrapChain(id))
            if (candidate.frontProxyId > 0) hopIds.add(candidate.frontProxyId)
            val origin = HopOrigin(outbound, listOf(ChainGroup(candidate.groupName, candidate.landingProxyId, candidate.frontProxyId)))
            val invalid = if (options.validate) chains.candidateError(hopIds, origin) else ""
            if (invalid.isNotEmpty()) {
                skipped[id] = invalid
                continue
            }
            val mark = ChainBuildMark(state)
            val tag = chains.buildOutboundChain(
                ChainRequest(
                    hopIds, options.chainPrefix?.let { hopTag(it, suffix) } ?: "${Tags.TEST_CHAIN_PREFIX}-$id",
                    origin = origin,
                ),
            )
            // skipFailedBuild (generate.cpp): a profile whose chain fails halfway is reported failed; the rest still test.
            if (state.failed) {
                if (!options.validate) return GeneratedConfig.failure(state.error)
                skipped[id] = state.error
                mark.rollback()
                suffix++
                continue
            }
            outboundTags.add(tag)
            tagToProfileId[tag] = id
            suffix++
        }
        // The group front and landing hops the up-front collection did not see.
        addEchResolverServers(state)

        state.outbounds.add(jsonObjectOf("type" to "direct", "tag" to Tags.DIRECT))
        state.coreConfig["outbounds"] = state.outbounds
        state.coreConfig["endpoints"] = state.endpoints
        val inbounds = JsonArray()
        val routeRules = JsonArray()
        // There is no route.final here, so an unrouted bridge would exit through the batch's first outbound.
        // A running tun owns the OS resolver, so the sidecar resolves against the probe box's dns-direct instead.
        val route = jsonObjectOf(
            "auto_detect_interface" to true,
            "default_domain_resolver" to directDomainResolver(ctx, state.defaultDnsServerTag),
        )
        if (routeRules.isNotEmpty()) route["rules"] = routeRules
        state.coreConfig["route"] = route
        state.coreConfig["inbounds"] = inbounds

        return GeneratedConfig(
            coreConfig = state.coreConfig.toCompact(),
            outboundTags = outboundTags,
            tagToProfileId = tagToProfileId,
            fullConfigs = fullConfigs,
            skipped = skipped,
            tunIPv4Cidr = null,
            error = null,
        )
    }

    /** classifyTestCandidate (:2236-2259): the skip reason, or null when the candidate is built. */
    private fun classifyTestCandidate(outbound: Outbound): String? {
        if (outbound.isExtraCore()) return "Skipping extra-core conf"
        if (outbound.type == "chain") {
            for (hopId in TypeAccess.chainHops(outbound)) {
                val hop = profiles.get(hopId) ?: continue
                if (hop.isExtraCore()) {
                    return "Skipping chain with terminal (extra-core) hop (cannot test)"
                }
            }
            return null
        }
        if (outbound.type == "tailscale") return "Skipping Tailscale conf"
        return null
    }

    // ------------------------------------------------------------------------------------------------ sections

    /** buildLogSection (:757-759). */
    private fun buildLogSection(state: BuildState) {
        state.coreConfig["log"] = jsonObjectOf("level" to settings.logLevel)
    }

    /** buildNTPSection (:761-771). */
    private fun buildNtpSection(state: BuildState) {
        if (!settings.ntpEnabled) return
        val ntp = jsonObjectOf(
            "enabled" to true,
            "server" to settings.ntpServer,
            "server_port" to settings.ntpServerPort,
            "detour" to if (settings.ntpOutbound == Tags.PROXY && !state.forTest) Tags.PROXY else Tags.DIRECT,
        )
        // The core refuses an empty or malformed interval; without one it uses 30m.
        val interval = validDuration(settings.ntpInterval)
        if (interval.isNotEmpty()) ntp["interval"] = interval
        state.coreConfig["ntp"] = ntp
    }

    /** buildCertificateSection (:773-776). */
    private fun buildCertificateSection(state: BuildState) {
        state.coreConfig["certificate"] = jsonObjectOf("store" to if (settings.useMozillaCerts) "mozilla" else "system")
    }

    /** buildInboundSection (:1118-1210): dns-in, mixed-in, tun-in, then the custom inbounds; bridges come later. */
    private fun buildInboundSection(state: BuildState) {
        if (state.forTest) return
        val inbounds = JsonArray()
        inbounds.add(jsonObjectOf("tag" to Tags.DNS_IN, "type" to "direct", "listen" to "127.0.0.1", "listen_port" to settings.dnsInPort))
        if (settings.mixedInboundEnabled) {
            val mixed = jsonObjectOf(
                "tag" to Tags.MIXED_IN,
                "type" to "mixed",
                "listen" to settings.mixedListen,
                "listen_port" to settings.mixedPort,
            )
            if (settings.mixedAuth) {
                mixed["users"] = JsonArray.of(jsonObjectOf("username" to settings.mixedUsername, "password" to settings.mixedPassword))
            }
            inbounds.add(mixed)
        }
        if (settings.vpnMode) inbounds.add(buildTunInbound(state))
        appendCustomInbounds(state, inbounds)
        if (state.failed) return
        state.coreConfig["inbounds"] = inbounds
    }

    /** Validates the custom_inbound JSON before appending its inbounds: JSON shape, type, unique tags and listen endpoints. */
    private fun appendCustomInbounds(state: BuildState, inbounds: JsonArray) {
        val text = settings.customInboundJson.trim()
        if (text.isEmpty()) return
        val parsed = JsonInput.parse(text)
        if (parsed.error != 0) {
            state.error = "custom_inbound is not valid JSON"
            return
        }
        val root = parsed.value as? JsonObject
        if (root == null) {
            state.error = "custom_inbound must be a JSON object"
            return
        }
        val raw = root["inbounds"] ?: return
        if (raw !is JsonArray) {
            state.error = "custom_inbound.inbounds must be a list"
            return
        }
        val usedTags = HashSet<String>()
        val usedEndpoints = HashSet<String>()
        fun endpointKey(obj: JsonObject): String {
            if (!obj.contains("listen_port") || !obj.isNumber("listen_port")) return ""
            val port = obj.int("listen_port")
            if (port <= 0 || port > 65535) return ""
            val listen = obj.string("listen").ifEmpty { "::" }
            return "$listen:$port"
        }
        for (existing in inbounds) {
            val e = existing as? JsonObject ?: continue
            e.string("tag").takeIf { it.isNotEmpty() }?.let(usedTags::add)
            endpointKey(e).takeIf { it.isNotEmpty() }?.let(usedEndpoints::add)
        }
        for (item in raw) {
            if (item !is JsonObject) {
                state.error = "custom_inbound entries must be JSON objects"
                return
            }
            val type = item.string("type").trim()
            if (type.isEmpty()) {
                state.error = "custom_inbound inbound has no type"
                return
            }
            val label = item.string("tag").ifEmpty { type }
            val tag = item.string("tag")
            if (tag.isNotEmpty() && !usedTags.add(tag)) {
                state.error = "Duplicate inbound tag \"$tag\" in custom_inbound"
                return
            }
            if (item.contains("listen_port")) {
                if (!item.isNumber("listen_port")) {
                    state.error = "custom_inbound inbound \"$label\" has an invalid listen_port"
                    return
                }
                val port = item.int("listen_port")
                if (port < 0 || port > 65535) {
                    state.error = "custom_inbound inbound \"$label\" has an invalid listen_port"
                    return
                }
                if (port > 0) {
                    val key = endpointKey(item)
                    if (key.isNotEmpty() && !usedEndpoints.add(key)) {
                        state.error = "Duplicate inbound listen address $key in custom_inbound"
                        return
                    }
                }
            }
        }
        for (item in raw) inbounds.add(item)
    }

    /**
     * The tun inbound of :1141-1180 with the Android field set of design §2.4: no interface_name / auto_redirect
     * (the platform opens the device), per-app package lists instead of uid rules, the opt-in system HTTP proxy handed
     * to the VpnService builder through `platform.http_proxy`, and an explicit 1.14 `dns_mode`. No `stack`: sing-tun's
     * default, as on the desktop.
     */
    private fun buildTunInbound(state: BuildState): JsonObject {
        val tun = JsonObject()
        tun["tag"] = Tags.TUN_IN
        tun["type"] = "tun"
        tun["auto_route"] = true
        if (settings.autoRedirect) tun["auto_redirect"] = true
        tun["mtu"] = settings.tunMtu
        tun["strict_route"] = settings.tunStrictRoute
        state.tunIPv4Cidr = settings.tunIPv4Cidr
        val address = JsonArray.of(settings.tunIPv4Cidr)
        if (settings.ipv6Enabled) address.add(settings.tunIPv6Cidr)
        tun["address"] = address
        tun["route_exclude_address"] = JsonArray().also { array -> routeExcludeAddresses(state).forEach { array.add(it) } }
        // hijack (the 1.14 default, spelled out): OpenTun receives the tun's derived DNS address for the VPN builder
        // and connections to it are hijacked into the DNS module; "disabled" would leave apps on the LAN resolver,
        // which the bypassed private ranges keep outside the tun (fork docs/configuration/inbound/tun.md, dns_mode).
        tun["dns_mode"] = "hijack"
        if (settings.perAppEnabled) {
            val packages = JsonValues.stringArray(settings.perAppPackages.map { it.trim() })
            if (packages.isNotEmpty()) {
                val bypass = settings.perAppBypass
                tun[if (bypass) "exclude_package" else "include_package"] = packages
                if (settings.autoRedirect) {
                    // The VpnService Builder applies the packages above; the uid 0 auto_redirect helper
                    // matches UID ranges, resolved across users by SettingsMapper.
                    val uids = (if (bypass) settings.autoRedirectExcludeUids else settings.autoRedirectIncludeUids)
                        .distinct().sorted()
                    if (uids.isNotEmpty()) {
                        tun[if (bypass) "exclude_uid" else "include_uid"] = JsonArray().also { array ->
                            uids.forEach { array.add(it) }
                        }
                    }
                }
            }
        }
        // ProxyInfo carries no credentials: apps would only get 407 from a mixed inbound with users.
        if (settings.mixedInboundEnabled && settings.httpProxyEnabled && !settings.mixedAuth) {
            // The system proxy must point at an address the mixed inbound actually listens on. A wildcard listens
            // on loopback too, while a concrete LAN address only listens there (and is excluded from the tun below).
            val httpProxy = jsonObjectOf("enabled" to true, "server" to httpProxyHost(), "server_port" to settings.mixedPort)
            val bypass = JsonValues.stringArray(settings.httpProxyBypassDomains.map { it.trim() }.filter { it.isNotEmpty() }.distinct())
            if (bypass.isNotEmpty()) httpProxy["bypass_domain"] = bypass
            tun["platform"] = jsonObjectOf("http_proxy" to httpProxy)
        }
        return tun
    }

    /** The mixed inbound's listen host as an address a client on this device can connect to. */
    private fun httpProxyHost(): String = MixedInboundEndpoint.clientHost(settings.mixedListen)

    private fun isLoopbackHost(host: String): Boolean = MixedInboundEndpoint.isLoopbackHost(host)

    /**
     * route_exclude_address (:1158-1178): loopback, broadcast and the bypassed private ranges while the bypass is on,
     * plus the direct ip_cidr values with enable_tun_routing. Never route_exclude_address_set: the Android tun ignores
     * address sets (D13). The desktop cuts the tun subnet out only on macOS; Android needs it too, since the tun DNS
     * address (tun address + 1) lies in 172.16.0.0/12 and an excluded one takes every query out of the tunnel (D13).
     */
    private fun routeExcludeAddresses(state: BuildState): List<String> {
        val pre = state.prerequisites
        val excluded = ArrayList<String>()
        fun addExcluded(prefix: String) {
            if (prefix.isEmpty() || prefix in excluded) return
            // A tun without an IPv6 address has no IPv6 routes; IPv6 exclude prefixes would be rejected or meaningless.
            if (!settings.ipv6Enabled && prefix.contains(':')) return
            excluded.add(prefix)
        }
        if (settings.bypassLan) {
            addExcluded("127.0.0.0/8")
            addExcluded("255.255.255.255/32")
            pre.bypassedPrivateRanges.forEach(::addExcluded)
        }
        // The kill switch lets nothing out around the tun and the core, so direct IPs reach the direct outbound (#2100).
        if (settings.enableTunRouting && !settings.killSwitch) {
            // The route rule drops a bare IPv6's zone (Prefixable), so the exclusion must too; anything unparsable fails that rule anyway.
            for (item in pre.directIpCidrs) {
                var text = item.trim()
                val zone = text.indexOf('%')
                if (zone > 0 && text.substring(0, zone).contains(':') && !text.contains('/')) text = text.substring(0, zone)
                addExcluded(DnsServers.routeExcludePrefix(text))
            }
        }
        // A concrete mixed-inbound LAN address is the VPN's HTTP proxy target; never route it into the tun (loop).
        // Both the VPN's platform http_proxy and the root global http_proxy make apps dial this address.
        if (settings.mixedInboundEnabled && (settings.httpProxyEnabled || settings.rootGlobalProxy) && !settings.mixedAuth) {
            val host = httpProxyHost()
            if (!isLoopbackHost(host)) {
                addExcluded(DnsServers.routeExcludePrefix(host))
            }
        }
        var result: List<String> = excluded
        result = Cidrs.subtract(result, settings.tunIPv4Cidr)
        if (settings.ipv6Enabled) result = Cidrs.subtract(result, settings.tunIPv6Cidr)
        return result
    }

    /**
     * buildOutboundsSection (:1795-1911): the main chain (WARP in front of it while WARP is the exit), one chain per route
     * outbound, then bridges and `direct`. [origin] names a deleted hop of the main and route chains.
     */
    private fun buildOutboundsSection(
        state: BuildState, chains: ChainBuilder, reads: ProfileProvider, profile: Outbound, profileId: Long, groupId: Long,
        landingProxyId: Long, frontProxyId: Long, origin: HopOrigin,
    ) {
        val warpWrap = ExitHop.wraps(settings)
        // Exit first: the landing proxy becomes "proxy", the stored chain list is reversed, the front proxy is dialed directly.
        val hopIds = ArrayList<Long>()
        if (landingProxyId > 0) hopIds.add(landingProxyId)
        if (profile.type == "chain") hopIds.addAll(TypeAccess.chainHops(profile).asReversed()) else hopIds.add(profileId)
        if (frontProxyId > 0) hopIds.add(frontProxyId)
        if (hopIds.isEmpty()) {
            state.error = vtr(R.string.chain_step_no_hops)
            return
        }
        if (warpWrap) hopIds.add(0, WarpHop.PROFILE_ID)
        chains.buildOutboundChain(
            ChainRequest(hopIds, Tags.MAIN_CHAIN_PREFIX, includeProxy = true, warpWrap = warpWrap, origin = origin),
        )
        if (state.failed) return

        var routeSuffix = 0
        val routeGroups = state.prerequisites.routeOutboundGroups
        for (routeGroup in routeGroups) {
            // missingHopError asks the started profile's group first, then the others, among them this outbound's own.
            val routeOrigin = routeGroup.group?.let { HopOrigin(origin.profile, origin.groups + it) } ?: origin
            val hopIds = routeGroup.hopIds
            chains.buildOutboundChain(
                ChainRequest(
                    hopIds, Tags.ROUTE_CHAIN_PREFIX, link = hopIds.size > 1, startSuffix = routeSuffix,
                    origin = routeOrigin,
                ),
            )
            if (state.failed) return
            routeSuffix += hopIds.size
        }

        val inbounds = state.coreConfig.array("inbounds")
        state.coreConfig["inbounds"] = inbounds

        state.outbounds.add(jsonObjectOf("type" to "direct", "tag" to Tags.DIRECT))
        state.coreConfig["endpoints"] = state.endpoints
        state.coreConfig["outbounds"] = state.outbounds
    }

    /**
     * invalidProfileIDs (:1602-1620) over the plan's build: every member must pass the structural check of a test
     * candidate (hop scan, Build), and then the core check of [RoutingInput.memberCheck] when one is set.
     */
    private fun rejectedMembers(chains: ChainBuilder, reads: ProfileProvider, ids: List<Long>): Map<Long, String> {
        val rejected = LinkedHashMap<Long, String>()
        val valid = ArrayList<Pair<Long, Outbound>>()
        // A bad global fragment setting is not the member's fault; the desktop's IsValid passes it and the start names it.
        val fragmentError = OutboundChecks.fragmentSettingsError(buildContext)
        for (id in ids) {
            val outbound = reads.get(id) ?: continue
            val error = chains.candidateError(listOf(id))
            if (error.isNotEmpty() && error != fragmentError) rejected[id] = error else valid.add(id to outbound)
        }
        val check = routing.memberCheck ?: return rejected
        if (valid.isNotEmpty()) rejected.putAll(check.rejected(valid, buildContext))
        return rejected
    }

    /**
     * buildDNSSection (:873-1114) without the Tailscale, extra-core and DNS-server hijack rules. The DNS
     * values in [settings] are RouteDns::Current's; a routing profile with its own DNS also overrides the DNS object.
     */
    private fun buildDnsSection(state: BuildState, useDnsObj: Boolean) {
        if (useDnsObj && customDnsObject(state)) {
            val dns = state.customDnsObject!!.copy()
            if (settings.deferRuleSets && dns.isArray("rules")) {
                // As in appendDnsRoutingRules; a whole rule goes, since dropping only its rule_set would widen it.
                val rules = JsonArray()
                dns.array("rules").filterNot(::referencesRuleSet).forEach { rules.add(it) }
                dns["rules"] = rules
            }
            // A custom object stands in for the whole section, so it would otherwise drop the app-family guard:
            // in eBPF mode with vpn_ipv6 off the helper rejects non-DNS IPv6, and apps handed AAAA answers
            // would only time out. The guard is an app-level constraint, not part of the DNS policy the object
            // replaces, so it goes in front of the object's own rules. A `rules` value that is not an array is
            // left as it is: the core rejects it, as it did before.
            if (!dns.contains("rules") || dns.isArray("rules")) {
                appFamilyGuard(state)?.let { guard ->
                    val rules = JsonArray()
                    rules.add(guard)
                    dns.array("rules").forEach { rules.add(it) }
                    dns["rules"] = rules
                }
            }
            state.coreConfig["dns"] = dns
            return
        }
        var independentCache = false
        val servers = JsonArray()
        val rules = JsonArray()
        // Merged in front of `rules` at the end.
        val headRules = JsonArray()
        val race = DnsRace()
        // An empty setting still reaches buildDnsObj, which reports it.
        fun roleAddresses(text: String): List<String> = DnsServers.splitDnsAddresses(text).ifEmpty { listOf(text) }
        val directAddresses = roleAddresses(settings.directDns)
        val directTags = dnsRoleTags(Tags.DNS_DIRECT, directAddresses.size)
        race.members[Tags.DNS_DIRECT] = directTags

        if (!state.forTest) {
            val remoteAddresses = roleAddresses(settings.remoteDns)
            val remoteTags = dnsRoleTags(Tags.DNS_REMOTE, remoteAddresses.size)
            race.members[Tags.DNS_REMOTE] = remoteTags
            for ((i, address) in remoteAddresses.withIndex()) {
                val remoteDnsObj = DnsServers.buildDnsObj(address)
                remoteDnsObj["tag"] = remoteTags[i]
                remoteDnsObj["domain_resolver"] = Tags.DNS_LOCAL
                remoteDnsObj["detour"] = Tags.PROXY
                servers.add(remoteDnsObj)
            }
        }

        for ((i, address) in directAddresses.withIndex()) {
            val directDnsObj = DnsServers.buildDnsObj(address, state.forTest)
            directDnsObj["tag"] = directTags[i]
            directDnsObj["domain_resolver"] = Tags.DNS_LOCAL
            servers.add(directDnsObj)
        }

        appFamilyGuard(state)?.let { headRules.add(it) }

        if (!state.forTest && settings.dnsPredefinedEnable) {
            val predefined = PredefinedDns.parse(settings.dnsPredefinedRules) ?: emptyList()
            for (entry in predefined) {
                emitPredefinedFamily(headRules, entry.domain, entry.v4, "A")
                emitPredefinedFamily(headRules, entry.domain, entry.v6, "AAAA")
            }
        }

        if (!state.forTest && settings.dnsUseHosts) {
            servers.add(jsonObjectOf("tag" to Tags.DNS_HOSTS, "type" to "hosts"))
            // The transport NXDOMAINs whatever it cannot answer, hence the preferred_by gate and query_type limit.
            headRules.add(
                jsonObjectOf(
                    "preferred_by" to JsonArray.of(Tags.DNS_HOSTS),
                    "query_type" to JsonArray.of("A", "AAAA"),
                    "action" to "route",
                    "server" to Tags.DNS_HOSTS,
                    "disable_cache" to true,
                ),
            )
        }

        // An ad domain's HTTPS record carries ECH keys, which would hide from the route rule's sniffer the name it blocks on.
        // Ahead of the VPN gates, whose resolvers would hand the keys out. A deferred start leaves rule-sets out of DNS rules.
        if (!state.forTest && settings.adblockEnable && !settings.deferRuleSets) {
            headRules.add(
                jsonObjectOf(
                    "rule_set" to JsonArray.of(RuleSets.ADBLOCK_TAG),
                    "query_type" to JsonArray.of("HTTPS"),
                    "action" to "predefined",
                    "rcode" to "NOERROR",
                ),
            )
        }

        var remoteDnsTag = Tags.DNS_REMOTE

        if (settings.fakeDns) {
            val fakeServer = jsonObjectOf("tag" to Tags.DNS_FAKE, "type" to "fakeip", "inet4_range" to "198.18.0.0/15")
            // Keep both ranges whatever the settings: the FakeIP store loads its persisted mappings only while the
            // configured ranges equal the ones saved in cache.db, so dropping inet6_range for fakeip_disable_ipv6
            // made switching to such a route (or toggling the option) call FakeIPReset and forget every address
            // apps still had cached (TTL 600 s). The option answers AAAA empty with a rule instead.
            // Not fc00::/18: the Tun's fc00::/7 private-range bypass would route fake addresses outside it.
            fakeServer["inet6_range"] = "2001:db8::/32"
            servers.add(fakeServer)
            if (settings.fakeIpDisableIpv6) {
                rules.add(jsonObjectOf("query_type" to JsonArray.of("AAAA"), "action" to "predefined"))
            }
            rules.add(jsonObjectOf("query_type" to JsonArray.of("A", "AAAA"), "action" to "route", "server" to Tags.DNS_FAKE))
            independentCache = true
        }

        // Below the fakeip rule, which keeps answering A / AAAA for these sites as on the desktop (R6 §3.5).
        val pre = state.prerequisites
        // Ahead of the site lists, so on its network a rule's DNS server wins the way its route does.
        for ((server, conditions, selectors) in pre.conditionalDns) {
            if (state.forTest && server == Tags.DNS_REMOTE) continue
            val direct = server == Tags.DNS_DIRECT
            appendDnsRoutingRules(
                rules, selectors, if (direct) Tags.DNS_DIRECT else remoteDnsTag,
                if (direct) buildContext.directDnsDisableIpv6 else settings.remoteDnsDisableIpv6, race, conditions,
            )
        }
        if (pre.needDirectDnsRules) appendDnsRoutingRules(rules, pre.directDns, Tags.DNS_DIRECT, buildContext.directDnsDisableIpv6, race)

        // A test box builds no dns-remote server at all, so its fall-through goes out direct.
        val useDirectFinalDns = state.forTest || settings.dnsFinalOut == Tags.DIRECT
        if (!state.forTest && pre.needProxyDnsRules && useDirectFinalDns) {
            appendDnsRoutingRules(rules, pre.proxyDns, remoteDnsTag, settings.remoteDnsDisableIpv6, race)
        }
        appendDnsRoute(
            rules, JsonObject(),
            if (useDirectFinalDns) Tags.DNS_DIRECT else remoteDnsTag,
            if (useDirectFinalDns) buildContext.directDnsDisableIpv6 else settings.remoteDnsDisableIpv6,
            race,
        )

        val dnsLocalObj = DnsServers.buildDnsObj(settings.underlyingDns.ifEmpty { "local" }, state.forTest)
        dnsLocalObj["tag"] = Tags.DNS_LOCAL
        servers.add(dnsLocalObj)

        // Named by the hops' domain_resolver only: the core's ECH query skips DNS rules.
        for ((tag, resolver) in state.echResolvers) servers.add(echResolverServer(tag, resolver, state.forTest))

        val allRules = JsonArray()
        for (rule in headRules) allRules.add(rule)
        for (rule in rules) allRules.add(rule)
        val dns = jsonObjectOf("servers" to servers, "rules" to allRules, "cache_capacity" to settings.dnsCacheCapacity)
        if (settings.dnsDisableCache) dns["disable_cache"] = true
        if (settings.dnsDisableExpire) dns["disable_expire"] = true
        if (settings.dnsReverseMapping) dns["reverse_mapping"] = true
        if (independentCache) dns["independent_cache"] = true
        val queryTimeout = validDuration(settings.dnsQueryTimeout)
        if (queryTimeout.isNotEmpty()) dns["timeout"] = queryTimeout
        // The core refuses the config outright when optimistic meets either cache switch.
        if (settings.dnsOptimistic && !settings.dnsDisableCache && !settings.dnsDisableExpire) {
            val optimisticTimeout = validDuration(settings.dnsOptimisticTimeout)
            dns["optimistic"] = if (optimisticTimeout.isEmpty()) true
            else jsonObjectOf("enabled" to true, "timeout" to optimisticTimeout)
        }
        state.coreConfig["dns"] = dns
    }

    /**
     * #90, Android-only: without FakeIP apps resolve names themselves, so the route's `resolve` action only ever sees
     * IP literals and an "only" resolve strategy did nothing. This answers the other family empty for the queries
     * apps send instead. It is no rule `strategy`: that needs the legacy DNS mode, which the query_type rules here
     * rule out (dns/router.go resolveLegacyDNSMode). Proxy-server and direct-domain lookups name their server
     * (domain_resolver) and never walk the rules, so only the app-facing inbounds are affected. ipv6_only is left out
     * while the tun has no IPv6 address: Android then keeps VPN apps off IPv6, and A-less answers would cut them off.
     */
    private fun appFamilyGuard(state: BuildState): JsonObject? {
        if (state.forTest) return null
        val noV6Tunnel = (settings.vpnMode || settings.rootEbpf) && !settings.ipv6Enabled
        val dropped = when {
            settings.fakeDns -> if (noV6Tunnel) "AAAA" else return null
            settings.resolveDomainStrategy == "ipv4_only" -> "AAAA"
            settings.resolveDomainStrategy == "ipv6_only" -> if (noV6Tunnel) return null else "A"
            // A VPN without an IPv6 address cannot carry IPv6: stop handing apps AAAA records they can only time out on.
            else -> if (noV6Tunnel) "AAAA" else return null
        }
        return jsonObjectOf(
            "inbound" to JsonArray.of(Tags.DNS_IN, Tags.MIXED_IN, Tags.TUN_IN),
            "query_type" to JsonArray.of(dropped),
            "action" to "predefined",
        )
    }

    // The desktop never stores a malformed duration (dialog_manage_routes.cpp:230-237) and the core rejects one.
    private fun validDuration(text: String): String {
        val t = QtStrings.trimmed(text)
        return if (t.isEmpty() || !isValidDuration(t)) "" else t
    }

    /**
     * appendDnsRoutingRules (:386-399): one rule-set rule and one inline rule that always carries all four keys, both
     * narrowed by the route rule's network [conditions] if it has any.
     */
    private fun appendDnsRoutingRules(
        rules: JsonArray, selectors: DomainSelectors, server: String, disableIPv6: Boolean, race: DnsRace,
        conditions: JsonObject = JsonObject(),
    ) {
        // A DNS rule pins the DNS mode a set's metadata implies at start (dns/router.go:229-276): the download of a
        // set that started empty could flip it and be refused before it is cached (rule_set_remote.go:214), so
        // every later start would fail on it again.
        if (selectors.ruleSets.isNotEmpty() && !settings.deferRuleSets) {
            appendDnsRoute(rules, conditions.copy().merge(jsonObjectOf("rule_set" to selectors.ruleSets)), server, disableIPv6, race)
        }
        if (selectors.hasInlineConditions()) {
            appendDnsRoute(
                rules,
                conditions.copy().merge(
                    jsonObjectOf(
                        "domain" to selectors.domains,
                        "domain_suffix" to selectors.suffixes,
                        "domain_keyword" to selectors.keywords,
                        "domain_regex" to selectors.regexes,
                    )
                ),
                server, disableIPv6, race,
            )
        }
    }

    /** A DNS rule, or a logical one's sub-rule, that matches a rule-set. */
    private fun referencesRuleSet(rule: Any): Boolean =
        rule is JsonObject && (rule.contains("rule_set") || rule.array("rules").any(::referencesRuleSet))

    // "*." is rewritten to the queried name by the core; a family without an address is refused rather than passed
    // through, else the other family defeats the override (:936-957).
    private fun emitPredefinedFamily(rules: JsonArray, domain: String, addresses: List<String>, type: String) {
        if (addresses.isEmpty()) {
            rules.add(jsonObjectOf("domain" to domain, "action" to "predefined", "query_type" to type, "rcode" to "NXDOMAIN"))
            return
        }
        val answers = JsonArray()
        for (address in addresses) answers.add("*. IN $type $address")
        rules.add(jsonObjectOf("domain" to domain, "action" to "predefined", "query_type" to type, "rcode" to "NOERROR", "answer" to answers))
    }

    /**
     * appendDnsRoute (generate.cpp): the AAAA guard answers empty instead of falling through to another server. A role
     * with several servers ([DnsRace]) races them: one `evaluate` per member, then a `respond` per member and
     * definitive rcode, then a SERVFAIL on the same conditions.
     */
    private fun appendDnsRoute(rules: JsonArray, conditions: JsonObject, server: String, disableIPv6: Boolean, race: DnsRace) {
        if (disableIPv6) {
            val guard = conditions.copy()
            guard["query_type"] = JsonArray.of("AAAA")
            guard["action"] = "predefined"
            rules.add(guard)
        }
        val members = race.members[server].orEmpty()
        if (members.size < 2) {
            val route = conditions.copy()
            route["action"] = "route"
            route["server"] = server
            rules.add(route)
            return
        }
        // Evaluates precede the race rules: an armed race rule would hold back each later non-speculative evaluate.
        val prefix = "race${race.groups++}-"
        for ((i, member) in members.withIndex()) {
            val evaluate = conditions.copy()
            evaluate["action"] = "evaluate"
            evaluate["server"] = member
            evaluate["tag"] = "$prefix$i"
            rules.add(evaluate)
        }
        for (rcode in listOf("NOERROR", "NXDOMAIN")) {
            for (i in members.indices) {
                rules.add(jsonObjectOf("match_response" to "$prefix$i", "response_rcode" to rcode, "action" to "respond", "race" to true))
            }
        }
        // Held until every race rule missed; without it the query would fall through to a later rule's server.
        val fail = conditions.copy()
        fail["action"] = "predefined"
        fail["rcode"] = "SERVFAIL"
        rules.add(fail)
    }

    /** buildRouteSection (:1957-2146) for a structured route profile. */
    private fun buildRouteSection(state: BuildState, route: RouteProfile) {
        val sourceIndexes = ArrayList<Int>()
        val profileRules = getRouteRules(state, route, sourceIndexes)
        if (state.failed) return
        val rules = JsonArray()
        val origins = state.routeRuleOrigins
        fun append(rule: JsonObject, kind: RouteRuleOriginKind, name: String = "") {
            rules.add(rule)
            origins.add(RouteRuleOrigin(kind, name = name))
        }
        append(jsonObjectOf("action" to "sniff"), RouteRuleOriginKind.SNIFF)
        if (settings.resolveDomainStrategy.isNotEmpty()) {
            append(
                jsonObjectOf("inbound" to JsonArray.of(Tags.MIXED_IN, Tags.TUN_IN), "action" to "resolve", "strategy" to settings.resolveDomainStrategy),
                RouteRuleOriginKind.RESOLVE,
            )
        }
        append(jsonObjectOf("protocol" to "dns", "action" to "hijack-dns"), RouteRuleOriginKind.DNS_HIJACK)
        if (!state.forTest) append(jsonObjectOf("inbound" to Tags.DNS_IN, "action" to "reject"), RouteRuleOriginKind.DNS_INBOUND_REJECT)
        // The build copy lacks the disabled rules; an origin names a rule by its place in the stored profile.
        val storedIndexes = storedRules().map { it.index }
        for ((i, rule) in profileRules.withIndex()) {
            rules.add(rule)
            val source = sourceIndexes[i]
            origins.add(
                if (source < 0) RouteRuleOrigin(RouteRuleOriginKind.AD_BLOCK)
                else RouteRuleOrigin(RouteRuleOriginKind.PROFILE_RULE, storedIndexes.getOrElse(source) { source }, route.rules[source].name)
            )
        }
        val defaultOutbound = route.default_outbound_id
        val finalTag = when (defaultOutbound) {
            OutboundIds.BLOCK -> Tags.DIRECT
            OutboundIds.WARP_BYPASS -> if (ExitHop.wraps(settings)) Tags.WARP_BYPASS else Tags.PROXY
            else -> OutboundIds.toName(defaultOutbound)
        }
        // A block default is a direct final that nothing reaches (:2064-2068, :2126-2128).
        if (defaultOutbound == OutboundIds.BLOCK) append(jsonObjectOf("action" to "reject"), RouteRuleOriginKind.BLOCK_FINAL)

        val routeObj = JsonObject()
        routeObj["rules"] = rules
        routeObj["rule_set"] = buildRuleSetArray(state)
        routeObj["final"] = if (defaultOutbound > 0) {
            state.prerequisites.outboundMap[defaultOutbound] ?: OutboundIds.toName(defaultOutbound)
        } else {
            finalTag
        }
        if (settings.trafficStats) routeObj["find_process"] = true
        if (state.defaultDnsServerTag.isNotEmpty()) {
            routeObj["default_domain_resolver"] = directDomainResolver(buildContext, state.defaultDnsServerTag)
        }
        if (settings.vpnMode) routeObj["auto_detect_interface"] = true
        state.coreConfig["route"] = routeObj
    }

    /**
     * get_route_rules(false, outboundMap) (RouteProfile.cpp:593-628) with get_rule_json (RouteRule.cpp:82-190): empty
     * rules ([RouteRule.isEmpty]) are skipped, custom ones with a log line, since one imported or restored without
     * conditions would catch all traffic; the adblock reject goes in front of the first rule stored as `route`, else last.
     * Endpoint rules are skipped (no auxiliary endpoints on Android), rule-level TLS spoof is dropped (D8), so is a
     * TLS fragment fallback delay the core would refuse (an imported value; the editor checks its own), so is
     * tls_record_fragment next to tls_fragment on route-options, and a rule
     * whose apps include unidentified ones, or that has both apps and package regexes, becomes a logical rule
     * ([RouteRule.toConfigJson]).
     */
    private fun getRouteRules(state: BuildState, route: RouteProfile, sourceIndexes: MutableList<Int>? = null): JsonArray {
        val out = JsonArray()
        var addedAdblock = false
        val stored = storedRules()
        for ((index, rule) in route.rules.withIndex()) {
            val type = RuleType.ofId(rule.type)
            if (type == RuleType.ENDPOINT_PREFERRED_BY) continue
            if (rule.isEmpty()) {
                if (type == RuleType.CUSTOM) {
                    val label = ruleLabel(rule, stored.getOrNull(index)?.index ?: index)
                    Logs.w("Skipping rule \"$label\" of routing profile \"${route.name}\": it has no match conditions")
                }
                continue
            }
            val json = rule.toConfigJson(state.prerequisites.outboundMap[rule.outbound_id])
            if (json.isEmpty()) {
                state.error = "Aborted generating routing section, an error has occurred"
                return out
            }
            var stripped = json.contains("tls_spoof")
            json.remove("tls_spoof")
            json.remove("tls_spoof_method")
            if (json.contains("tls_fragment_fallback_delay") && validDuration(json.string("tls_fragment_fallback_delay")).isEmpty()) {
                json.remove("tls_fragment_fallback_delay")
                stripped = true
            }
            // Mutually exclusive for route-options only (rule_action.go; a route action embeds the raw options unchecked);
            // an imported rule can carry both, the editor cannot.
            if (json.string("action") == "route-options" && json.contains("tls_fragment") && json.contains("tls_record_fragment")) {
                json.remove("tls_record_fragment")
            }
            // The core refuses a route-options rule left without options ("empty route option action").
            if (stripped && json.string("action") == "route-options" && ROUTE_OPTION_KEYS.none { json.contains(it) }) continue
            // By the stored action: the desktop keeps a bypass rule as bypass, so the reject goes after it there.
            if (!addedAdblock && settings.adblockEnable && json.string("action") == "route" && stored.getOrNull(index)?.value?.action != "bypass") {
                out.add(adblockRule())
                sourceIndexes?.add(-1)
                addedAdblock = true
            }
            out.add(json)
            sourceIndexes?.add(index)
        }
        if (!addedAdblock && settings.adblockEnable) {
            out.add(adblockRule())
            sourceIndexes?.add(-1)
        }
        return out
    }

    // no_drop: past 50 rejects in 30 s the core would silently drop instead, stalling ad-heavy pages on SYN retries.
    private fun adblockRule(): JsonObject =
        jsonObjectOf("action" to "reject", "no_drop" to true, "rule_set" to JsonArray.of(RuleSets.ADBLOCK_TAG))

    /**
     * buildRuleSetArray (:1916-1955): the profile's sets, then adblock; always present. No update_interval or
     * http_client, so the core refreshes each set every 24 h through route.final, as on the desktop. A deferred start
     * ([GeneratorSettings.deferRuleSets], Android-only) adds an empty initial_path and a download through `proxy`.
     */
    private fun buildRuleSetArray(state: BuildState): JsonArray {
        val out = JsonArray()
        val sets = state.prerequisites.ruleSets
        for ((tag, url) in sets) out.add(remoteRuleSet(tag, url))
        if (settings.adblockEnable && !sets.containsKey(RuleSets.ADBLOCK_TAG)) {
            out.add(remoteRuleSet(RuleSets.ADBLOCK_TAG, RuleSets.mirrorLink(RuleSets.ADBLOCK_URL, settings.rulesetMirror)))
        }
        return out
    }

    private fun remoteRuleSet(tag: String, url: String): JsonObject {
        val format = RuleSets.urlFormat(url).ifEmpty { RuleSets.FORMAT_BINARY }
        val ruleSet = jsonObjectOf("type" to "remote", "tag" to tag, "format" to format, "url" to url)
        if (settings.deferRuleSets) {
            // StartContext reads initial_path only without a cached copy, instead of failing the start on a fetch
            // (rule_set_remote.go:97-140); the updater then fetches such a set right away (rule_set_updater.go:45-50).
            ruleSet["initial_path"] = if (format == RuleSets.FORMAT_SOURCE) EMPTY_SOURCE_RULE_SET_PATH else EMPTY_RULE_SET_PATH
            ruleSet["http_client"] = jsonObjectOf("detour" to Tags.PROXY)
        }
        return ruleSet
    }

    /** buildExperimentalSection (:2133-2155). */
    private fun buildExperimentalSection(state: BuildState) {
        if (state.forTest) return
        val experimental = JsonObject()
        if (settings.clashApiEnabled) {
            // An empty host would listen on every interface.
            var listenHost = settings.clashApiListen.trim().ifEmpty { "127.0.0.1" }
            if (listenHost.contains(':') && !listenHost.startsWith('[') && Validation.ip(listenHost.substringBefore('%'), Family.V6).isEmpty()) {
                listenHost = "[$listenHost]"
            }
            val clashApi = jsonObjectOf(
                "external_controller" to "$listenHost:${settings.clashApiPort}",
                "secret" to settings.clashApiSecret,
            )
            if (settings.clashApiExternalUi.isNotEmpty()) clashApi["external_ui"] = settings.clashApiExternalUi
            experimental["clash_api"] = clashApi
        }
        // enabled is unconditional: the same file backs the remote rule-set cache and the auto-selector's last pick.
        // FakeIP mappings are always kept: apps still dial the previous run's fake addresses (TTL 600 s) after a
        // restart, which Android does on every reload, and a fresh store does not know them.
        experimental["cache_file"] = jsonObjectOf(
            "enabled" to true,
            "store_fakeip" to (settings.dnsPersistCache || settings.fakeDns),
            "store_dns" to settings.dnsPersistCache,
        )
        state.coreConfig["experimental"] = experimental
    }

    /**
     * buildServicesSection (:2186-2212): the core builds the traffic tracker from the mere presence of an api service;
     * with a port it also serves the sing-box dashboard, the copy the app bundles and unpacks into [DASHBOARD_PATH]
     * before the start, like the desktop.
     */
    private fun buildServicesSection(state: BuildState) {
        if (state.forTest) return
        val dashboard = settings.apiPort > 0
        if (!dashboard && !settings.trafficStats) return
        val api = jsonObjectOf(
            "type" to "api",
            "listen" to "127.0.0.1",
            "listen_port" to if (dashboard) settings.apiPort else 0,
            "secret" to settings.apiSecret,
        )
        if (dashboard) {
            // Defaults to "*", i.e. any page the user visits could reach loopback.
            api["access_control_allow_origin"] = JsonArray.of("http://127.0.0.1:${settings.apiPort}")
            api["dashboard"] = jsonObjectOf("enabled" to true, "path" to DASHBOARD_PATH)
        }
        state.coreConfig["services"] = JsonArray.of(api)
    }

    /** The first IPv4 tun address of a custom full config (:2316-2331). */
    private fun tunIPv4CidrOf(core: JsonObject): String? {
        for (item in core.array("inbounds")) {
            val inbound = item as? JsonObject ?: continue
            if (inbound.string("type") != "tun") continue
            val addresses = if (inbound.isString("address")) listOf(inbound.string("address")) else inbound.array("address").strings()
            val cidr = addresses.firstOrNull { it.isNotEmpty() && !it.contains(':') }
            if (cidr != null) return cidr
        }
        return null
    }

    companion object {
        /**
         * apiDashboardDir (generate.h:10-11), the api service's `dashboard.path` relative to the core's working dir;
         * not the Clash external_ui dir, which holds a different UI.
         */
        const val DASHBOARD_PATH = "sb-dashboard"

        /** The empty binary rule-set a deferred start begins uncached sets with, relative to the core's working dir. */
        const val EMPTY_RULE_SET_PATH = "empty-rule-set.srs"
        const val EMPTY_SOURCE_RULE_SET_PATH = "empty-rule-set.json"

        private val SELECTOR_PREFIXES = listOf("ruleset:", "domain:", "suffix:", "keyword:", "regex:", "ip:")

        /**
         * The JSON fields of the fork's RawRouteOptionsActionOptions (option/rule_action.go). network_type is a match
         * condition there, not an option, so it never keeps a route-options rule from being empty.
         */
        private val ROUTE_OPTION_KEYS = listOf(
            "override_address", "override_port", "network_strategy", "fallback_delay", "udp_disable_domain_unmapping",
            "udp_connect", "udp_timeout", "tls_fragment", "tls_fragment_fallback_delay", "tls_record_fragment", "tls_spoof",
            "tls_spoof_method",
        )

        /** IsValidDuration (generate.cpp): the sing-box duration grammar ([Validation.duration]), not negative, e.g. `1m30s`. */
        @JvmStatic
        fun isValidDuration(text: String): Boolean {
            if (QtStrings.trimmed(text).isEmpty()) return false
            return Validation.duration(text, Validation.DurationRule(Empty.Required)).isEmpty()
        }
    }
}

/** ChainBuildMark (generate.cpp): what buildOutboundChain leaves behind, so a test batch can drop a profile whose chain failed halfway. */
private class ChainBuildMark(private val state: BuildState) {
    private val outbounds = state.outbounds.size
    private val endpoints = state.endpoints.size
    private val singIngressTags = state.singIngressTags.size
    private val echResolvers = HashSet(state.echResolvers.keys)

    private fun <T> truncate(list: MutableList<T>, size: Int) {
        while (list.size > size) list.removeAt(list.size - 1)
    }

    fun rollback() {
        state.outbounds.truncate(outbounds)
        state.endpoints.truncate(endpoints)
        truncate(state.singIngressTags, singIngressTags)
        state.echResolvers.keys.retainAll(echResolvers)
        state.error = ""
    }
}

/** Records every profile id a build reads (buildProfileSink, generate.cpp:411-418). */
private class RecordingProfiles(private val inner: ProfileProvider) : ProfileProvider {
    val ids = LinkedHashSet<Long>()

    override fun get(id: Long): Outbound? = inner.get(id)?.also { ids.add(id) }

    override fun groupOf(id: Long): ProfileGroup? = inner.groupOf(id)
}

/** kChainStepSyntheticIdBase (generate.cpp): far below every sentinel id (-1, WarpHop.PROFILE_ID). */
private const val CHAIN_STEP_SYNTHETIC_ID_BASE = -2_000_000L

/**
 * TestBuildOptions (generate.cpp): [chainPrefix] numbers the candidates `<prefix>-<n>` from 1 instead of
 * `proxy-<profile id>`; without [validate] a candidate is not checked first and a failed build fails the whole box.
 */
private class TestBuildOptions(val chainPrefix: String? = null, val validate: Boolean = true) {
    companion object {
        val DEFAULT = TestBuildOptions()
    }
}
