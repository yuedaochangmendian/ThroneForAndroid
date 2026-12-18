package io.nekohasekai.sagernet.outbound.config

import io.nekohasekai.sagernet.outbound.BuildContext
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.types.Custom
import io.nekohasekai.sagernet.outbound.types.Socks
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.route.RuleSetCatalog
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
}
