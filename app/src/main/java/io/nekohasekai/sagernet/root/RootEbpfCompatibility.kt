package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.route.RouteRule

/**
 * Conditions of the active routing profile that cannot survive the root eBPF helper's forwarding
 * path: the app core receives the helper's traffic as one ordinary SOCKS connection from the helper
 * process to `mixed-in` (127.0.0.1, helper UID/source port), so package/process, inbound, and
 * source address/port conditions no longer describe the originating app. Detecting them up front
 * turns a silently wrong route into an explicit startup error listing the rules.
 */
object RootEbpfCompatibility {

    data class Problem(val ruleLabel: String, val fields: List<String>)

    private val UNSUPPORTED_FIELDS: List<Pair<String, (RouteRule) -> Boolean>> = listOf(
        "package_name" to { rule -> rule.package_name.any { it.isNotBlank() } },
        "package_name_regex" to { rule -> rule.package_name_regex.any { it.isNotBlank() } },
        "process_name" to { rule -> rule.process_name.any { it.isNotBlank() } },
        "process_path" to { rule -> rule.process_path.any { it.isNotBlank() } },
        "process_path_regex" to { rule -> rule.process_path_regex.any { it.isNotBlank() } },
        "inbound" to { rule -> rule.inbound.any { it.isNotBlank() } },
        "source_ip_cidr" to { rule -> rule.source_ip_cidr.any { it.isNotBlank() } },
        "source_ip_is_private" to { rule -> rule.source_ip_is_private },
        "source_port" to { rule -> rule.source_port.any { it.isNotBlank() } },
        "source_port_range" to { rule -> rule.source_port_range.any { it.isNotBlank() } },
    )

    fun problems(profile: RouteProfile?): List<Problem> {
        if (profile == null) return emptyList()
        val problems = ArrayList<Problem>()
        profile.rules.forEachIndexed { index, rule ->
            if (rule.disabled) return@forEachIndexed
            val fields = unsupportedFields(rule)
            if (fields.isNotEmpty()) {
                val label = rule.name.trim().ifEmpty { "#${index + 1}" }
                problems.add(Problem(label, fields))
            }
        }
        return problems
    }

    fun unsupportedFields(rule: RouteRule): List<String> =
        UNSUPPORTED_FIELDS.filter { (_, present) -> present(rule) }.map { it.first }
}
