package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.route.RouteRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RootEbpfCompatibilityTest {

    @Test
    fun flagsUnsupportedIdentityConditionsAndSkipsDisabledRules() {
        val profile = RouteProfile()
        profile.rules = mutableListOf(
            RouteRule().apply { name = "by app"; package_name.add("com.example.app") },
            RouteRule().apply {
                name = "disabled"
                disabled = true
                process_name.add("curl")
            },
            RouteRule().apply {
                inbound.add("tun-in")
                source_ip_cidr.add("10.0.0.0/8")
                source_port.add("1234")
            },
            RouteRule().apply { domain_suffix.add("example.com") },
        )
        val problems = RootEbpfCompatibility.problems(profile)
        assertEquals(2, problems.size)
        assertEquals("by app", problems[0].ruleLabel)
        assertEquals(listOf("package_name"), problems[0].fields)
        assertEquals("#3", problems[1].ruleLabel)
        assertEquals(listOf("inbound", "source_ip_cidr", "source_port"), problems[1].fields)
    }

    @Test
    fun cleanProfileHasNoProblems() {
        val profile = RouteProfile()
        profile.rules = mutableListOf(
            RouteRule().apply { domain_keyword.add("ads") },
            RouteRule().apply { ip_cidr.add("203.0.113.0/24"); source_ip_is_private = false },
        )
        assertTrue(RootEbpfCompatibility.problems(profile).isEmpty())
        assertTrue(RootEbpfCompatibility.problems(null).isEmpty())
    }
}
