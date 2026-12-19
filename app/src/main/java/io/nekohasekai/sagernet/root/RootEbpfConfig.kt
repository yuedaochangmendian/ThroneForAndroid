package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.outbound.config.DnsServers
import io.nekohasekai.sagernet.outbound.config.GeneratorSettings
import io.nekohasekai.sagernet.outbound.config.MixedInboundEndpoint
import io.nekohasekai.sagernet.utils.AppUidResolver
import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the minimal sing-box config run inside the root eBPF helper process:
 *   eBPF inbound -> normal sing-box router -> SOCKS5 to the app's local mixed inbound.
 *
 * DNS from intercepted apps is hijacked by the helper's DNS module and forwarded to the app core's
 * local `dns-in` listener (127.0.0.1:core_dns_in_port). The app core's route then sniffs the query,
 * hijacks it before the dns-in reject guard, and answers with its complete DNS policy (route-profile
 * DNS, direct/remote servers, predefined hosts, FakeIP, adblock, IPv6 handling). The helper keeps a
 * single cache-less UDP transport so no second DNS policy can drift from the app's settings.
 */
object RootEbpfConfig {

    private const val DNS_CORE_TAG = "dns-core"

    /** The levels sing-box accepts for log.level. */
    private val LOG_LEVELS = setOf("trace", "debug", "info", "warn", "error", "fatal", "panic")

    fun build(): String {
        val settings = SettingsMapper.generatorSettings()
        val packages = if (settings.perAppEnabled) {
            settings.perAppPackages.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        } else {
            emptyList()
        }
        val resolved = if (packages.isNotEmpty()) AppUidResolver.resolve(packages) else null
        val warnings = ArrayList<String>()
        val config = buildConfig(
            settings = settings,
            appUid = android.os.Process.myUid(),
            perAppUids = resolved?.uids.orEmpty(),
            onWarning = warnings::add,
        )
        warnings.forEach { Logs.w("root-ebpf: $it") }
        return config
    }

    /** Pure builder for tests (no Android APIs); [onWarning] reports policy caveats. */
    internal fun buildConfig(
        settings: GeneratorSettings,
        appUid: Int,
        perAppUids: Collection<Int>,
        onWarning: (String) -> Unit = {},
    ): String {
        val dnsInPort = settings.dnsInPort
        require(dnsInPort in 1..65535) { "dns-in port $dnsInPort is out of range" }
        val mixedHost = MixedInboundEndpoint.clientHost(settings.inboundAddress)

        val config = JSONObject()
        // Follow the app's log level so a diagnostic capture (trace/debug) also shows the helper's
        // routing of intercepted traffic; the helper's lines reach the app log through its stdout.
        val logLevel = settings.logLevel.trim().lowercase().takeIf { it in LOG_LEVELS } ?: "warn"
        config.put("log", JSONObject().put("level", logLevel))
        // Use the core's embedded Mozilla roots: the app_process helper has no Android UI/Context for
        // system-store loading, while the core may still need a trust store for its own machinery.
        config.put("certificate", JSONObject().put("store", "mozilla"))

        val dns = JSONObject()
            .put(
                "servers",
                JSONArray().put(
                    JSONObject()
                        .put("tag", DNS_CORE_TAG)
                        .put("type", "udp")
                        .put("server", MixedInboundEndpoint.LOOPBACK)
                        .put("server_port", dnsInPort),
                ),
            )
            .put(
                "rules",
                JSONArray().put(
                    JSONObject()
                        .put("action", "route")
                        .put("server", DNS_CORE_TAG),
                ),
            )
            // The app core owns DNS caching, FakeIP allocation and every DNS policy rule.
            .put("disable_cache", true)
        config.put("dns", dns)

        // Exclude this app's UID: its normal core dials the proxy servers itself and would otherwise be
        // captured by the helper's eBPF inbound and forwarded back to its own mixed inbound forever.
        // UID 0 keeps the root helper's own helper sockets (including DNS to dns-in) outside interception.
        val excludeUids = linkedSetOf(appUid, 0)
        val includeUids = linkedSetOf<Int>()
        val perAppListed = settings.perAppEnabled && settings.perAppPackages.any { it.isNotBlank() }
        if (perAppListed) {
            val resolved = perAppUids.distinct().sorted()
            if (settings.perAppBypass) {
                excludeUids.addAll(resolved)
            } else {
                includeUids.addAll(resolved)
            }
        }
        val local = JSONObject()
            .put("enabled", true)
            .put("data_plane", "cgroup")
            // respect_policy applies the UID filter before DNS hijacking: dns_mode=hijack would
            // still capture port 53 from bypassed/direct apps, breaking their local DNS. For
            // intercepted apps port 53 is hijacked and forwarded to the app core's dns-in.
            .put("dns_mode", "respect_policy")
            // Always let the eBPF helper own both families: with vpn_ipv6 off the route below
            // rejects IPv6 after DNS hijacking, so browser IPv6 traffic can never leak around it.
            .put("ipv6", true)
            .put("bypass_private_address", settings.bypassLan)
        if (perAppListed && !settings.perAppBypass) {
            val includeArray = JSONArray()
            if (includeUids.isEmpty()) {
                // The selected packages are gone (or unresolved): configure an include list that
                // intercepts nothing useful (appUid is also excluded) so no app is captured by accident.
                includeArray.put(appUid)
                onWarning("per-app include packages resolved to no UID; intercepting no apps")
            } else {
                includeUids.forEach { includeArray.put(it) }
            }
            local.put("include_uid", includeArray)
        }
        val excludeArray = JSONArray()
        excludeUids.forEach { excludeArray.put(it) }
        local.put("exclude_uid", excludeArray)

        if (settings.bypassLan) {
            val configured = settings.privateRanges
                .mapNotNull { DnsServers.routeExcludePrefix(it) }
                .toSet()
            val defaults = GeneratorSettings.DEFAULT_PRIVATE_RANGES
                .mapNotNull { DnsServers.routeExcludePrefix(it) }
            // eBPF's bypass_private_address covers its fixed private ranges. User ranges removed from
            // the list are re-intercepted through bypass_exclude; ranges outside the built-in set
            // cannot be added to the kernel bypass table and are reported instead of silently failing.
            val relevant = defaults
            val removed = relevant.filter { it !in configured }
            if (removed.isNotEmpty()) {
                local.put("bypass_exclude", JSONArray().also { array -> removed.forEach { array.put(it) } })
            }
            val builtInSet = relevant.toSet() + setOf(
                "0.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "255.255.255.255/32",
                "::/128", "::1/128",
            )
            val extensions = configured.filter { it !in builtInSet }
            if (extensions.isNotEmpty()) {
                onWarning(
                    "custom private ranges cannot extend the eBPF private bypass table " +
                        "(bypass_private_address uses fixed ranges): ${extensions.joinToString(", ")}",
                )
            }
        }
        val ebpfInbound = JSONObject()
            .put("type", "ebpf")
            .put("tag", "ebpf-in")
            .put("network", JSONArray().put("tcp").put("udp"))
            .put("local", local)
        config.put("inbounds", JSONArray().put(ebpfInbound))

        val proxyOutbound = JSONObject()
            .put("type", "socks")
            .put("tag", "proxy")
            .put("server", mixedHost)
            .put("server_port", settings.mixedPort)
            .put("version", "5")
        if (settings.mixedAuth) {
            proxyOutbound.put("username", settings.mixedUsername)
            proxyOutbound.put("password", settings.mixedPassword)
        }
        config.put(
            "outbounds",
            JSONArray()
                .put(proxyOutbound)
                .put(JSONObject().put("type", "direct").put("tag", "direct")),
        )

        val route = JSONObject()
        val routeRules = JSONArray()
            .put(JSONObject().put("action", "sniff"))
            .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        if (!settings.ipv6Enabled) {
            // DNS is hijacked above (the app core answers AAAA empty); everything else over IPv6
            // fails fast instead of leaving the device outside the proxy.
            routeRules.put(JSONObject().put("ip_version", 6).put("action", "reject"))
        }
        route.put("rules", routeRules)
        route.put("final", "proxy")
        route.put("default_domain_resolver", JSONObject().put("server", DNS_CORE_TAG))
        config.put("route", route)
        return config.toString()
    }
}
