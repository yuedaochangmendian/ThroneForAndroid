package io.nekohasekai.sagernet.outbound.config

import io.nekohasekai.sagernet.outbound.BuildContext
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.types.Custom
import io.nekohasekai.sagernet.outbound.types.Socks
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.route.RuleSetCatalog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigGeneratorTest {

    private fun socks(id: Long, name: String, server: String): Outbound = Socks().apply {
        this.name = name
        this.server = server
        serverPort = 1080
    }

    private fun generator(
        profiles: Map<Long, Outbound>,
        route: RouteProfile = RouteProfile.defaultProfile(),
        settings: GeneratorSettings = GeneratorSettings(),
        ctx: BuildContext = BuildContext.DEFAULT,
    ): ConfigGenerator = ConfigGenerator(
        profiles = { id -> profiles[id] },
        settings = settings,
        buildContext = ctx,
        routing = RoutingInput(route, RuleSetCatalog(emptyList())),
    )

    private fun build(generator: ConfigGenerator, profileId: Long = 1L): GeneratedConfig =
        generator.build(profileId)

    @Test
    fun positiveDefaultOutboundGetsRouteChainAndFinalTag() {
        val profiles = mapOf(
            1L to socks(1L, "main", "127.0.0.1"),
            2L to socks(2L, "default-exit", "127.0.0.2"),
        )
        val route = RouteProfile.defaultProfile().apply { default_outbound_id = 2L }
        val generated = build(generator(profiles, route))
        assertTrue(generated.error.orEmpty(), generated.ok)

        val config = JSONObject(generated.coreConfig)
        val routeObj = config.getJSONObject("route")
        assertEquals("route-0", routeObj.getString("final"))
        val outbounds = config.getJSONArray("outbounds")
        var found = false
        for (i in 0 until outbounds.length()) {
            val obj = outbounds.getJSONObject(i)
            if (obj.optString("tag") == "route-0") {
                found = true
                assertEquals("127.0.0.2", obj.getString("server"))
            }
        }
        assertTrue("route-0 outbound missing", found)
    }

    @Test
    fun customDnsObjectUsesMatchingServerForDomainResolver() {
        val dnsObject = """{"servers":[{"type":"udp","server":"1.1.1.1","tag":"my-dns"}],"rules":[]}"""
        val generated = build(
            generator(
                mapOf(1L to socks(1L, "main", "127.0.0.1")),
                settings = GeneratorSettings(dnsObject = dnsObject),
                ctx = BuildContext(useDnsObject = true),
            )
        )
        assertTrue(generated.error.orEmpty(), generated.ok)
        val route = JSONObject(generated.coreConfig).getJSONObject("route")
        assertEquals("my-dns", route.getJSONObject("default_domain_resolver").getString("server"))
    }

    @Test
    fun customDnsObjectPrefersItsDnsDirectServer() {
        val dnsObject = """{"servers":[{"type":"udp","server":"1.1.1.1","tag":"other"},{"type":"udp","server":"8.8.8.8","tag":"dns-direct"}],"rules":[]}"""
        val generated = build(
            generator(
                mapOf(1L to socks(1L, "main", "127.0.0.1")),
                settings = GeneratorSettings(dnsObject = dnsObject),
                ctx = BuildContext(useDnsObject = true),
            )
        )
        assertTrue(generated.error.orEmpty(), generated.ok)
        val route = JSONObject(generated.coreConfig).getJSONObject("route")
        assertEquals("dns-direct", route.getJSONObject("default_domain_resolver").getString("server"))
    }

    @Test
    fun customDnsObjectWithoutServersOmitsDanglingResolver() {
        val dnsObject = """{"servers":[],"rules":[]}"""
        val generated = build(
            generator(
                mapOf(1L to socks(1L, "main", "127.0.0.1")),
                settings = GeneratorSettings(dnsObject = dnsObject),
                ctx = BuildContext(useDnsObject = true),
            )
        )
        assertTrue(generated.error.orEmpty(), generated.ok)
        val route = JSONObject(generated.coreConfig).getJSONObject("route")
        assertFalse(route.has("default_domain_resolver"))
    }

    @Test
    fun customInboundDuplicateTagIsRejected() {
        val custom = """{"inbounds":[{"type":"socks","tag":"dns-in","listen":"127.0.0.1","listen_port":19999}]}"""
        val generated = build(generator(mapOf(1L to socks(1L, "main", "127.0.0.1")), settings = GeneratorSettings(customInboundJson = custom)))
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("Duplicate inbound tag"))
    }

    @Test
    fun customInboundDuplicateListenEndpointIsRejected() {
        val custom = """{"inbounds":[{"type":"socks","tag":"extra","listen":"127.0.0.1","listen_port":5533}]}"""
        val generated = build(generator(mapOf(1L to socks(1L, "main", "127.0.0.1")), settings = GeneratorSettings(customInboundJson = custom)))
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("Duplicate inbound listen address"))
    }

    @Test
    fun invalidCustomOutboundJsonFailsGeneration() {
        val custom = Custom().apply {
            name = "custom"
            subtype = Custom.CUSTOM_OUTBOUND
            config = "{}"
        }
        val generated = build(generator(mapOf(1L to custom)))
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("missing its type"))
    }

    @Test
    fun invalidCustomFullConfigFailsGeneration() {
        val custom = Custom().apply {
            name = "full"
            subtype = Custom.CUSTOM_FULL_CONFIG
            config = """{"log":{}}"""
        }
        val generated = build(generator(mapOf(1L to custom)))
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("outbounds list"))
    }

    private fun buildWithDnsObject(dnsObject: String): GeneratedConfig = build(
        generator(
            mapOf(1L to socks(1L, "main", "127.0.0.1")),
            settings = GeneratorSettings(dnsObject = dnsObject),
            ctx = BuildContext(useDnsObject = true),
        )
    )

    @Test
    fun blankDnsObjectFallsBackToGeneratedDns() {
        val generated = buildWithDnsObject("   ")
        assertTrue(generated.error.orEmpty(), generated.ok)
        val config = JSONObject(generated.coreConfig)
        val route = config.getJSONObject("route")
        assertEquals("dns-direct", route.getJSONObject("default_domain_resolver").getString("server"))
        assertTrue(config.getJSONObject("dns").getJSONArray("servers").length() > 0)
    }

    @Test
    fun malformedDnsObjectFailsGeneration() {
        val generated = buildWithDnsObject("{")
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("valid JSON object"))
    }

    @Test
    fun dnsObjectWithoutServersArrayFailsGeneration() {
        val generated = buildWithDnsObject("""{"rules":[]}""")
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("servers must be a JSON array"))
    }

    @Test
    fun dnsObjectServerWithoutTypeFailsGeneration() {
        val generated = buildWithDnsObject("""{"servers":[{"tag":"my-dns","server":"1.1.1.1"}],"rules":[]}""")
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("has no type"))
    }

    @Test
    fun dnsObjectServerWithoutTagFailsGeneration() {
        val generated = buildWithDnsObject("""{"servers":[{"type":"udp","server":"1.1.1.1"}],"rules":[]}""")
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("has no tag"))
    }

    @Test
    fun dnsObjectDuplicateTagFailsGeneration() {
        val generated = buildWithDnsObject(
            """{"servers":[{"type":"udp","server":"1.1.1.1","tag":"dup"},{"type":"udp","server":"8.8.8.8","tag":"dup"}],"rules":[]}""",
        )
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("duplicate server tag"))
    }

    @Test
    fun dnsObjectAddressServerWithoutServerFailsGeneration() {
        val generated = buildWithDnsObject("""{"servers":[{"type":"udp","tag":"my-dns"}],"rules":[]}""")
        assertFalse(generated.ok)
        assertTrue(generated.error.orEmpty().contains("has no server"))
    }

    private fun hasAaaaGuard(generated: GeneratedConfig): Boolean {
        val rules = JSONObject(generated.coreConfig).getJSONObject("dns").getJSONArray("rules")
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            if (rule.optString("action") == "predefined" &&
                rule.optJSONArray("query_type")?.let { array ->
                    (0 until array.length()).any { array.optString(it) == "AAAA" }
                } == true
            ) return true
        }
        return false
    }

    @Test
    fun rootEbpfWithoutIpv6DropsAaaaForAppInbounds() {
        val profiles = mapOf(1L to socks(1L, "main", "127.0.0.1"))
        val disabled = build(generator(profiles, settings = GeneratorSettings(rootEbpf = true, ipv6Enabled = false)))
        assertTrue(disabled.error.orEmpty(), disabled.ok)
        assertTrue(hasAaaaGuard(disabled))

        val enabled = build(generator(profiles, settings = GeneratorSettings(rootEbpf = true, ipv6Enabled = true)))
        assertTrue(enabled.error.orEmpty(), enabled.ok)
        assertFalse(hasAaaaGuard(enabled))

        // Non-VPN, non-eBPF proxy mode keeps the previous behavior (no app-family guard).
        val proxyOnly = build(generator(profiles, settings = GeneratorSettings(ipv6Enabled = false)))
        assertTrue(proxyOnly.error.orEmpty(), proxyOnly.ok)
        assertFalse(hasAaaaGuard(proxyOnly))
    }

    @Test
    fun customDnsObjectKeepsTheAaaaGuardInEbpfModeWithoutIpv6() {
        // A custom DNS object replaces the whole section, but the app-family guard is an app-level constraint:
        // without it the helper rejects non-DNS IPv6 while the core keeps handing apps AAAA answers.
        val dnsObject = """{"servers":[{"type":"udp","server":"1.1.1.1","tag":"my-dns"}],"rules":[]}"""
        val generated = build(
            generator(
                mapOf(1L to socks(1L, "main", "127.0.0.1")),
                settings = GeneratorSettings(rootEbpf = true, ipv6Enabled = false, dnsObject = dnsObject),
                ctx = BuildContext(useDnsObject = true),
            )
        )
        assertTrue(generated.error.orEmpty(), generated.ok)
        val dns = JSONObject(generated.coreConfig).getJSONObject("dns")
        assertEquals("my-dns", dns.getJSONArray("servers").getJSONObject(0).getString("tag"))
        assertTrue(hasAaaaGuard(generated))
        // The guard goes in front of the object's own rules.
        val rules = dns.getJSONArray("rules")
        assertEquals("predefined", rules.getJSONObject(0).getString("action"))

        // With IPv6 on there is nothing to guard, so the object's rules stay as written.
        val withIpv6 = build(
            generator(
                mapOf(1L to socks(1L, "main", "127.0.0.1")),
                settings = GeneratorSettings(rootEbpf = true, ipv6Enabled = true, dnsObject = dnsObject),
                ctx = BuildContext(useDnsObject = true),
            )
        )
        assertTrue(withIpv6.error.orEmpty(), withIpv6.ok)
        assertFalse(hasAaaaGuard(withIpv6))
        assertEquals(0, JSONObject(withIpv6.coreConfig).getJSONObject("dns").getJSONArray("rules").length())
    }

    @Test
    fun fakeipRangesStayStableWhenIpv6IsDisabled() {
        fun fakeipDns(disableIpv6: Boolean): JSONObject {
            val settings = GeneratorSettings(fakeDns = true, fakeIpDisableIpv6 = disableIpv6)
            val generated = build(generator(mapOf(1L to socks(1L, "main", "127.0.0.1")), settings = settings))
            assertTrue(generated.error.orEmpty(), generated.ok)
            return JSONObject(generated.coreConfig).getJSONObject("dns")
        }

        val enabled = fakeipDns(disableIpv6 = false)
        val disabled = fakeipDns(disableIpv6 = true)
        for (dns in listOf(enabled, disabled)) {
            val servers = dns.getJSONArray("servers")
            val fake = (0 until servers.length()).map { servers.getJSONObject(it) }
                .first { it.getString("type") == "fakeip" }
            assertEquals("198.18.0.0/15", fake.getString("inet4_range"))
            // The same ranges in both modes keep the persisted FakeIP store from being reset between profiles.
            assertEquals("2001:db8::/32", fake.getString("inet6_range"))
        }
        // Disabling IPv6 answers AAAA empty before the FakeIP rule rather than dropping the IPv6 range.
        val servers = disabled.getJSONArray("servers")
        val fakeTag = (0 until servers.length()).map { servers.getJSONObject(it) }
            .first { it.getString("type") == "fakeip" }.getString("tag")
        val rules = disabled.getJSONArray("rules")
        val fakeRuleIndex = (0 until rules.length()).map { rules.getJSONObject(it) }
            .indexOfFirst { it.optString("action") == "route" && it.optString("server") == fakeTag }
        assertTrue(fakeRuleIndex > 0)
        val guard = rules.getJSONObject(fakeRuleIndex - 1)
        assertEquals("predefined", guard.getString("action"))
        assertEquals("AAAA", guard.getJSONArray("query_type").getString(0))
    }

    @Test
    fun rootGlobalProxyExcludesConcreteLanInboundAddressFromTun() {
        val settings = GeneratorSettings(
            vpnMode = true,
            mixedInboundEnabled = true,
            inboundAddress = "192.168.1.50",
            bypassLan = false,
            rootGlobalProxy = true,
        )
        val generated = build(generator(mapOf(1L to socks(1L, "main", "127.0.0.1")), settings = settings))
        assertTrue(generated.error.orEmpty(), generated.ok)
        val inbounds = JSONObject(generated.coreConfig).getJSONArray("inbounds")
        var excluded: JSONArray? = null
        for (i in 0 until inbounds.length()) {
            val inbound = inbounds.getJSONObject(i)
            if (inbound.optString("type") == "tun") excluded = inbound.optJSONArray("route_exclude_address")
        }
        val array = excluded ?: error("tun inbound has no route_exclude_address")
        val values = (0 until array.length()).map { array.getString(it) }
        assertTrue(values.toString(), values.contains("192.168.1.50/32"))
    }
}
