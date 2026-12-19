package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.outbound.config.GeneratorSettings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootEbpfConfigTest {

    private fun baseSettings() = GeneratorSettings(
        dnsInPort = 5533,
        inboundAddress = "::",
        mixedPort = 2080,
        ipv6Enabled = false,
        bypassLan = true,
        perAppEnabled = false,
        perAppPackages = emptyList(),
    )

    @Test
    fun dnsForwardsToCoreDnsInWithNoOwnPolicy() {
        val config = JSONObject(RootEbpfConfig.buildConfig(baseSettings(), appUid = 10123, perAppUids = emptyList()))
        val servers = config.getJSONObject("dns").getJSONArray("servers")
        assertEquals(1, servers.length())
        val server = servers.getJSONObject(0)
        assertEquals("udp", server.getString("type"))
        assertEquals("127.0.0.1", server.getString("server"))
        assertEquals(5533, server.getInt("server_port"))
        assertEquals("dns-core", server.getString("tag"))
        assertTrue(config.getJSONObject("dns").getBoolean("disable_cache"))
        val rules = config.getJSONObject("dns").getJSONArray("rules")
        assertEquals(1, rules.length())
        assertEquals("dns-core", rules.getJSONObject(0).getString("server"))
        assertEquals("dns-core", config.getJSONObject("route").getJSONObject("default_domain_resolver").getString("server"))
        assertFalse(config.toString().contains("8.8.8.8"))
        assertFalse(config.has("dns-direct"))
    }

    @Test
    fun localPolicyUsesRespectPolicyIpv6AndAppUidExclusion() {
        val config = JSONObject(
            RootEbpfConfig.buildConfig(baseSettings(), appUid = 10123, perAppUids = emptyList()),
        )
        val local = config.getJSONArray("inbounds").getJSONObject(0).getJSONObject("local")
        assertEquals("cgroup", local.getString("data_plane"))
        assertEquals("respect_policy", local.getString("dns_mode"))
        assertTrue(local.has("ipv6"))
        // Both families are captured so vpn_ipv6 off cannot leak IPv6 around the helper.
        assertTrue(local.getBoolean("ipv6"))
        assertTrue(local.getBoolean("bypass_private_address"))
        val routeRules = config.getJSONObject("route").getJSONArray("rules")
        val rejectV6 = (0 until routeRules.length()).map { routeRules.getJSONObject(it) }
            .any { it.optInt("ip_version") == 6 && it.optString("action") == "reject" }
        assertTrue(rejectV6)
        val excluded = local.getJSONArray("exclude_uid").let { array -> (0 until array.length()).map { array.getInt(it) } }
        assertTrue(excluded.contains(10123))
        assertTrue(excluded.contains(0))
        assertFalse(local.has("include_uid"))
    }

    @Test
    fun ipv6EnabledAndBypassLanDisabledAreHonored() {
        val settings = baseSettings().copy(ipv6Enabled = true, bypassLan = false)
        val config = JSONObject(RootEbpfConfig.buildConfig(settings, appUid = 10123, perAppUids = emptyList()))
        val local = config.getJSONArray("inbounds").getJSONObject(0).getJSONObject("local")
        assertTrue(local.getBoolean("ipv6"))
        assertFalse(local.getBoolean("bypass_private_address"))
        assertFalse(local.has("bypass_exclude"))
        val routeRules = config.getJSONObject("route").getJSONArray("rules")
        assertFalse(
            (0 until routeRules.length()).map { routeRules.getJSONObject(it) }
                .any { it.optInt("ip_version") == 6 && it.optString("action") == "reject" },
        )
    }

    @Test
    fun includeModeCarriesResolvedUidsAndEmptyIncludeMatchesNothing() {
        val settings = baseSettings().copy(
            perAppEnabled = true,
            perAppBypass = false,
            perAppPackages = listOf("com.example.a", "com.example.b"),
        )
        val config = JSONObject(
            RootEbpfConfig.buildConfig(settings, appUid = 10123, perAppUids = listOf(10200, 10300)),
        )
        val local = config.getJSONArray("inbounds").getJSONObject(0).getJSONObject("local")
        val included = local.getJSONArray("include_uid").let { array -> (0 until array.length()).map { array.getInt(it) } }
        assertEquals(listOf(10200, 10300), included)

        val warnings = ArrayList<String>()
        val empty = JSONObject(
            RootEbpfConfig.buildConfig(settings, appUid = 10123, perAppUids = emptyList(), onWarning = warnings::add),
        )
        val emptyLocal = empty.getJSONArray("inbounds").getJSONObject(0).getJSONObject("local")
        val emptyInclude = emptyLocal.getJSONArray("include_uid")
        assertEquals(1, emptyInclude.length())
        assertEquals(10123, emptyInclude.getInt(0))
        assertTrue(warnings.any { it.contains("no UID") })
    }

    @Test
    fun excludeModeAddsResolvedUidsToExcludeList() {
        val settings = baseSettings().copy(
            perAppEnabled = true,
            perAppBypass = true,
            perAppPackages = listOf("com.example.a"),
        )
        val config = JSONObject(RootEbpfConfig.buildConfig(settings, appUid = 10123, perAppUids = listOf(10200, 123456)))
        val local = config.getJSONArray("inbounds").getJSONObject(0).getJSONObject("local")
        val excluded = local.getJSONArray("exclude_uid").let { array -> (0 until array.length()).map { array.getInt(it) } }
        assertTrue(excluded.containsAll(listOf(0, 10123, 10200, 123456)))
        assertFalse(local.has("include_uid"))
    }

    @Test
    fun removedPrivateDefaultsBecomeBypassExcludeAndCustomRangesWarn() {
        val settings = baseSettings().copy(
            privateRanges = listOf("10.0.0.0/8", "192.168.0.0/16", "100.99.0.0/16"),
        )
        val warnings = ArrayList<String>()
        val config = JSONObject(
            RootEbpfConfig.buildConfig(settings, appUid = 10123, perAppUids = emptyList(), onWarning = warnings::add),
        )
        val local = config.getJSONArray("inbounds").getJSONObject(0).getJSONObject("local")
        val bypassExclude = local.getJSONArray("bypass_exclude").let { array ->
            (0 until array.length()).map { array.getString(it) }
        }
        assertTrue(bypassExclude.contains("172.16.0.0/12"))
        assertTrue(bypassExclude.contains("169.254.0.0/16"))
        assertFalse(bypassExclude.contains("10.0.0.0/8"))
        assertTrue(warnings.any { it.contains("100.99.0.0/16") })
    }

    @Test
    fun socksOutboundUsesReachableMixedHostAndAuth() {
        val settings = baseSettings().copy(
            inboundAddress = "0.0.0.0",
            mixedPort = 2081,
            mixedAuth = true,
            mixedUsername = "u",
            mixedPassword = "p",
        )
        val config = JSONObject(RootEbpfConfig.buildConfig(settings, appUid = 10123, perAppUids = emptyList()))
        val proxy = config.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("socks", proxy.getString("type"))
        assertEquals("127.0.0.1", proxy.getString("server"))
        assertEquals(2081, proxy.getInt("server_port"))
        assertEquals("u", proxy.getString("username"))
        assertEquals("p", proxy.getString("password"))
    }

    @Test
    fun helperLogLevelFollowsTheConfiguredLogLevel() {
        val normal = baseSettings().copy(logLevel = "Trace")
        val trace = JSONObject(RootEbpfConfig.buildConfig(normal, appUid = 10123, perAppUids = emptyList()))
        assertEquals("trace", trace.getJSONObject("log").getString("level"))

        val invalid = baseSettings().copy(logLevel = "verbose")
        val fallback = JSONObject(RootEbpfConfig.buildConfig(invalid, appUid = 10123, perAppUids = emptyList()))
        assertEquals("warn", fallback.getJSONObject("log").getString("level"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidDnsPortIsRejected() {
        RootEbpfConfig.buildConfig(baseSettings().copy(dnsInPort = 0), appUid = 1, perAppUids = emptyList())
    }
}
