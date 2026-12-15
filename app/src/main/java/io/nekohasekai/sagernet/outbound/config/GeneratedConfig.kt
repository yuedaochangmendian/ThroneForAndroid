package io.nekohasekai.sagernet.outbound.config

/**
 * BuildConfigResult / BuildTestConfigResult (include/configs/generate.h:35-63) as the service layer consumes them:
 * every JSON document is compact, key-sorted text.
 *
 * - [coreConfig]: the sing-box config.
 * - [outboundTags] / [tagToProfileId]: the ingress tag of every built test candidate (`proxy-<id>-0`,
 *   and its profile id (test builds only).
 * - [fullConfigs]: custom `fullconfig` test candidates passed through with their `inbounds` emptied, by profile id.
 * - [skipped]: test candidates that were not built, with the reason.
 * - [tunIPv4Cidr]: the tun address of the started config (generated tun inbound or the custom full config's).
 * - [error]: null on success.
 * - [involvedProfileIds]: every profile a started config was built from (the started profile, chain hops, the
 *   group's landing / front proxy, auto-selector members, route outbounds and their hops), so an edit to any of
 *   them can prompt a restart (`involvedProfiles`, generate.h:48-49); empty for test builds and failures.
 */
class GeneratedConfig(
    @JvmField val coreConfig: String,
    @JvmField val outboundTags: List<String>,
    @JvmField val tagToProfileId: Map<String, Long>,
    @JvmField val fullConfigs: Map<Long, String>,
    @JvmField val skipped: Map<Long, String>,
    @JvmField val tunIPv4Cidr: String?,
    @JvmField val error: String?,
    @JvmField val involvedProfileIds: Set<Long> = emptySet(),
    /** One per route.rules entry of a started config (`routeRuleOrigins`, generate.h); empty for a custom full config and test builds. */
    @JvmField val routeRuleOrigins: List<RouteRuleOrigin> = emptyList(),
    /** Outbound tag -> the display name of the profile it stands for (`outboundNames`, generate.h); started configs only. */
    @JvmField val outboundNames: Map<String, String> = emptyMap(),
) {
    val ok: Boolean get() = error == null

    companion object {
        @JvmStatic
        fun failure(error: String): GeneratedConfig = GeneratedConfig(
            coreConfig = "",
            outboundTags = emptyList(),
            tagToProfileId = emptyMap(),
            fullConfigs = emptyMap(),
            skipped = emptyMap(),
            tunIPv4Cidr = null,
            error = error,
        )
    }
}

/** One profile to test (BuildTestConfig takes profiles with their group's front / landing proxy, generate.cpp:2614-2621). */
class TestCandidate @JvmOverloads constructor(
    @JvmField val id: Long,
    /** The group's landing proxy id; 0 or negative when the group has none. */
    @JvmField val landingProxyId: Long = -1,
    /** The group's front proxy id; 0 or negative when the group has none. */
    @JvmField val frontProxyId: Long = -1,
    /** The group's name, for the error when its landing / front proxy is gone. */
    @JvmField val groupName: String = "",
)

/**
 * ChainStepProbe (generate.h): [hop] indexes the chain editor's top-first hop list, the list's size standing for the
 * group's landing proxy; [alone] dials it by itself rather than through every hop above it.
 */
class ChainStepProbe(@JvmField val hop: Int, @JvmField val alone: Boolean)

/**
 * ChainStepTestBuild (generate.h) of [ConfigGenerator.buildChainStepTest]: [build] is the test box of the probes,
 * [tagToProbe] its ingress tags. [invalidHops] failed IsValid and were not probed; [error] is empty on success.
 */
class ChainStepBuild(
    @JvmField val error: String = "",
    @JvmField val build: GeneratedConfig? = null,
    @JvmField val tagToProbe: Map<String, ChainStepProbe> = emptyMap(),
    @JvmField val invalidHops: Set<Int> = emptySet(),
    @JvmField val hasLanding: Boolean = false,
)
