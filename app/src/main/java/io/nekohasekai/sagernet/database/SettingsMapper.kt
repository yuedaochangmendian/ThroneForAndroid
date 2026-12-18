package io.nekohasekai.sagernet.database

import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.outbound.BuildContext
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.OutboundChecks
import io.nekohasekai.sagernet.outbound.OutboundFactory
import io.nekohasekai.sagernet.outbound.config.GeneratorSettings
import io.nekohasekai.sagernet.outbound.config.MemberCheck
import io.nekohasekai.sagernet.outbound.config.RoutingInput
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.jsonObjectOf
import io.nekohasekai.sagernet.outbound.types.Custom
import io.nekohasekai.sagernet.route.RouteDns
import io.nekohasekai.sagernet.route.RouteProfile
import io.throneproj.mobile.Mobile
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * DataStore -> the config generator's settings and build-time globals, and RouteManager / the profile tables -> its
 * routing input. The UI process (config export) and the :bg process (running instances, URL / speed tests) map them
 * identically, except that only :bg, where the core is loaded, lets the core check auto-selector members.
 * Every desktop key maps onto the field that names it; the Android-only inputs are the service mode, the per-app
 * lists and the system HTTP proxy switch and bypass list.
 */
object SettingsMapper {

    /**
     * [profile] (by default that of current_route_id, the first profile when it is gone), the rule-set list and, in
     * :bg, the core's member check.
     */
    fun routingInput(profile: RouteProfile = RouteManager.current()): RoutingInput = RoutingInput(
        profile,
        RouteManager.catalog(),
        if (SagerNet.application.isBgProcess) CoreMemberCheck else null,
    )

    /** The core half of IsValid where the core is loaded (:bg), else null. */
    fun memberCheck(): MemberCheck? = if (SagerNet.application.isBgProcess) CoreMemberCheck else null

    /** The DNS fields come from [dns], the routing profile's own DNS (RouteDns::Current), when given. */
    fun generatorSettings(dns: RouteDns? = null): GeneratorSettings {
        val mixedEnabled = !DataStore.mixedInboundDisabled
        val vpnMode = DataStore.vpnModeActive
        val clashApi = DataStore.coreBoxClashApi
        val routeDns = dns ?: RouteDnsSettings.global()
        val perAppPackages = GeneratorSettings.splitLines(DataStore.individual)
        val autoRedirect = DataStore.rootAutoRedirect && vpnMode
        var autoRedirectIncludeUids: List<Int> = emptyList()
        var autoRedirectExcludeUids: List<Int> = emptyList()
        if (autoRedirect && DataStore.proxyApps && perAppPackages.isNotEmpty()) {
            val resolved = io.nekohasekai.sagernet.utils.AppUidResolver.resolve(perAppPackages).uids
            if (DataStore.bypass) {
                autoRedirectExcludeUids = resolved
            } else {
                // No selected package installed: mirror VpnService.openTun, which then allows only this
                // app instead of capturing every app (no include list would mean all apps to the helper).
                autoRedirectIncludeUids = resolved.ifEmpty { listOf(android.os.Process.myUid()) }
            }
        }
        return GeneratorSettings(
            logLevel = DataStore.logLevel,
            ntpEnabled = DataStore.enableNtp,
            ntpServer = DataStore.ntpServerAddress,
            ntpServerPort = DataStore.ntpServerPort,
            ntpInterval = DataStore.ntpInterval,
            ntpOutbound = DataStore.ntpOutbound,
            useMozillaCerts = DataStore.useMozillaCerts,
            dnsInPort = DataStore.coreDnsInPort,
            mixedInboundEnabled = mixedEnabled,
            inboundAddress = DataStore.inboundAddress.ifBlank { SettingsRegistry.LOOPBACK_ADDRESS },
            mixedPort = DataStore.inboundSocksPort,
            mixedAuth = DataStore.inboundAuth,
            mixedUsername = DataStore.inboundUser,
            mixedPassword = DataStore.inboundPass,
            customInboundJson = DataStore.customInbound,
            vpnMode = vpnMode,
            rootEbpf = DataStore.rootEbpf,
            autoRedirect = autoRedirect,
            tunMtu = DataStore.vpnMtu,
            // strict_route is fixed on Android (decision D7).
            tunStrictRoute = true,
            tunIPv4Cidr = DataStore.vpnTunIpv4Cidr,
            tunIPv6Cidr = DataStore.vpnTunIpv6Cidr,
            ipv6Enabled = DataStore.vpnIpv6,
            bypassLan = !DataStore.disablePrivateRangeBypass,
            privateRanges = DataStore.vpnPrivateRanges,
            perAppEnabled = DataStore.proxyApps,
            perAppBypass = DataStore.bypass,
            perAppPackages = perAppPackages,
            autoRedirectIncludeUids = autoRedirectIncludeUids,
            autoRedirectExcludeUids = autoRedirectExcludeUids,
            httpProxyEnabled = DataStore.appendHttpProxy,
            rootGlobalProxy = DataStore.rootGlobalProxy,
            httpProxyBypassDomains = GeneratorSettings.splitLines(DataStore.httpProxyBypass),
            remoteDns = routeDns.remoteDns,
            remoteDnsDisableIpv6 = routeDns.remoteDnsDisableIpv6,
            directDns = routeDns.directDns,
            underlyingDns = DataStore.coreBoxUnderlyingDns,
            dnsCacheCapacity = DataStore.dnsCacheCapacity,
            dnsDisableCache = DataStore.dnsDisableCache,
            dnsDisableExpire = DataStore.dnsDisableExpire,
            dnsPersistCache = DataStore.dnsPersistCache,
            dnsReverseMapping = DataStore.dnsReverseMapping,
            dnsObject = DataStore.dnsObject,
            dnsFinalOut = routeDns.dnsFinalOut,
            dnsOptimistic = DataStore.dnsOptimistic,
            dnsOptimisticTimeout = DataStore.dnsOptimisticTimeout,
            dnsQueryTimeout = DataStore.dnsQueryTimeout,
            dnsUseHosts = DataStore.dnsUseHosts,
            dnsPredefinedEnable = DataStore.dnsPredefinedEnable,
            dnsPredefinedRules = DataStore.dnsPredefinedRules,
            fakeDns = routeDns.fakeDns,
            fakeIpDisableIpv6 = routeDns.fakeIpDisableIpv6,
            resolveDomainStrategy = DataStore.domainStrategy,
            rulesetMirror = DataStore.rulesetMirror,
            adblockEnable = DataStore.adblockEnable,
            enableDnsRouting = routeDns.enableDnsRouting,
            enableTunRouting = DataStore.enableTunRouting,
            killSwitch = DataStore.killSwitch,
            trafficStats = DataStore.enableStats,
            apiPort = DataStore.coreBoxApiPort,
            apiSecret = DataStore.coreBoxApiSecret,
            clashApiEnabled = clashApi > 0,
            clashApiListen = DataStore.coreBoxClashListenAddr,
            clashApiPort = if (clashApi > 0) clashApi else -clashApi,
            clashApiSecret = DataStore.coreBoxClashApiSecret,
            testUrl = DataStore.testUrl,
            directTestUrl = DataStore.directTestUrl,
            exitThrough = DataStore.exitThrough,
            warpMode = DataStore.warpMode,
            warpEp = DataStore.warpEp,
            warpPrivateKey = DataStore.warpPrivateKey,
            warpPublicKey = DataStore.warpPublicKey,
            warpIfcAddrs = DataStore.warpIfcAddrs,
            warpReserved = DataStore.warpReserved,
            warpAmneziaPackets = DataStore.warpAmneziaPackets,
            warpMasqueEp = DataStore.warpMasqueEp,
            warpMasquePrivateKey = DataStore.warpMasquePrivateKey,
            warpMasquePeerPublicKey = DataStore.warpMasquePeerPublicKey,
            warpMasqueIfcAddrs = DataStore.warpMasqueIfcAddrs,
            warpMasqueSni = DataStore.warpMasqueSni,
            warpMasqueHttpMode = DataStore.warpMasqueHttpMode,
        )
    }

    /**
     * DataStore -> BuildContext: the preset globals and the domain strategies, with direct_dns_disable_ipv6 from [dns],
     * the routing profile's own DNS, when given. TLS spoof is never mapped (decision D8).
     */
    fun buildContext(dns: RouteDns? = null): BuildContext = BuildContext(
        skipCert = DataStore.skipCert,
        utlsFingerprint = DataStore.utlsFingerprint,
        muxDefaultOn = DataStore.muxDefaultOn,
        muxProtocol = DataStore.muxProtocol,
        muxMode = DataStore.muxMode,
        muxConcurrency = DataStore.muxConcurrency,
        muxMaxConnections = DataStore.muxMaxConnections,
        muxMinStreams = DataStore.muxMinStreams,
        muxPadding = DataStore.muxPadding,
        muxBrutal = DataStore.muxBrutal,
        muxBrutalUpMbps = DataStore.muxBrutalUpMbps,
        muxBrutalDownMbps = DataStore.muxBrutalDownMbps,
        fragmentImplementation = DataStore.fragmentImplementation,
        fragmentDefaultOn = DataStore.fragmentDefaultOn,
        fragmentSize = DataStore.fragmentSize.ifBlank { SettingsRegistry.FRAGMENT_SIZE.default },
        fragmentSleep = DataStore.fragmentSleep.ifBlank { SettingsRegistry.FRAGMENT_SLEEP.default },
        tlsTricksDefaultOn = DataStore.tlsTricksDefaultOn,
        h2IdleTimeout = DataStore.h2IdleTimeout,
        h2KeepAlivePeriod = DataStore.h2KeepAlivePeriod,
        h2StreamReceiveWindow = DataStore.h2StreamReceiveWindow,
        h2ConnectionReceiveWindow = DataStore.h2ConnectionReceiveWindow,
        h2MaxConcurrentStreams = DataStore.h2MaxConcurrentStreams,
        quicInitialPacketSize = DataStore.quicInitialPacketSize,
        quicDisablePathMtuDiscovery = DataStore.quicDisablePathMtuDiscovery,
        defaultDomainStrategy = DataStore.outboundDomainStrategy,
        directDnsDisableIpv6 = dns?.directDnsDisableIpv6 ?: DataStore.directDnsDisableIpv6,
        useDnsObject = DataStore.useDnsObject,
        routeOwnsDns = dns != null,
    )

    /**
     * IsValid (generate.cpp:2466-2525) on the loaded core, ten members at a time like invalidProfileIDs: a sing-box
     * member alone in `outbounds` / `endpoints` with the log level.
     */
    private object CoreMemberCheck : MemberCheck {
        override fun rejected(members: List<Pair<Long, Outbound>>, ctx: BuildContext): Map<Long, String> {
            if (members.isEmpty()) return emptyMap()
            val logLevel = DataStore.logLevel
            val pool = Executors.newFixedThreadPool(minOf(10, members.size))
            try {
                val verdicts = members.map { (_, outbound) -> pool.submit(Callable { coreError(outbound, ctx, logLevel) }) }
                val rejected = LinkedHashMap<Long, String>()
                for ((index, verdict) in verdicts.withIndex()) verdict.get()?.let { rejected[members[index].first] = it }
                return rejected
            } finally {
                pool.shutdown()
            }
        }

        private fun coreError(outbound: Outbound, ctx: BuildContext, logLevel: String): String? = try {
            when {
                else -> {
                    val built = outbound.buildChecked(ctx)
                    when {
                        // A bad global fragment setting fails every fragmenting member alike: not the member's fault.
                        !built.ok && built.error == OutboundChecks.fragmentSettingsError(ctx) -> null
                        !built.ok -> built.error
                        else -> {
                            val key = if (outbound.isEndpoint()) "endpoints" else "outbounds"
                            val config = jsonObjectOf(key to JsonArray.of(built.json), "log" to jsonObjectOf("level" to logLevel))
                            Mobile.checkConfig(config.toCompact())
                            null
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.message ?: e.toString()
        }
    }
}
