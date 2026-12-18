package io.nekohasekai.sagernet.bg.proto

import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.config.ChainStepBuild
import io.nekohasekai.sagernet.outbound.config.ConfigGenerator
import io.nekohasekai.sagernet.outbound.config.GeneratedConfig
import io.nekohasekai.sagernet.outbound.config.GeneratorSettings
import io.nekohasekai.sagernet.outbound.config.PortLease
import io.nekohasekai.sagernet.outbound.config.ProfileGroup
import io.nekohasekai.sagernet.outbound.config.ProfileProvider
import io.nekohasekai.sagernet.outbound.config.RoutingInput
import io.nekohasekai.sagernet.outbound.config.TestCandidate
import io.nekohasekai.sagernet.outbound.types.Custom
import io.nekohasekai.sagernet.route.RouteDns
import io.nekohasekai.sagernet.route.RouteProfile

/**
 * The config generator wired to the app: profiles come from the profile table, the settings and the build-time
 * globals from DataStore through [SettingsMapper], the route profile of the profile's group and the rule-set list from
 * RouteManager (test configs read the routing profile their candidates share, falling back to the global one when a
 * batch mixes profiles), the landing / front proxy from the profile's group.
 */
object CoreConfigs {

    /** Stored profiles and groups by id, each row read once per generation; null results are cached too. */
    private class DatabaseProfiles : ProfileProvider {
        private val rows = HashMap<Long, ProxyEntity?>()
        private val groups = HashMap<Long, ProxyGroup?>()

        private fun row(id: Long): ProxyEntity? {
            if (rows.containsKey(id)) return rows[id]
            val row = SagerDatabase.proxyDao.getById(id)
            rows[id] = row
            return row
        }

        fun groupId(id: Long): Long = row(id)?.groupId ?: -1L

        fun group(groupId: Long): ProxyGroup? {
            if (groupId <= 0L) return null
            if (groups.containsKey(groupId)) return groups[groupId]
            val group = SagerDatabase.groupDao.getById(groupId)
            groups[groupId] = group
            return group
        }

        fun routeIdFor(groupId: Long, globalRouteId: () -> Long): Long {
            val configured = group(groupId)?.routeId ?: -1L
            return if (configured > 0L && RouteManager.isUsable(configured)) configured else globalRouteId()
        }

        override fun get(id: Long): Outbound? = row(id)?.outbound

        override fun groupOf(id: Long): ProfileGroup? = profileGroup(group(row(id)?.groupId ?: -1L))
    }

    /** [dns]: the routing profile's own DNS, null for the global one; [settings] must be mapped with the same. */
    fun generator(
        routing: RoutingInput = RoutingInput.DEFAULT,
        settings: GeneratorSettings = SettingsMapper.generatorSettings(),
        dns: RouteDns? = null,
    ): ConfigGenerator = generator(DatabaseProfiles(), routing, settings, dns)

    private fun generator(
        reads: ProfileProvider,
        routing: RoutingInput,
        settings: GeneratorSettings,
        dns: RouteDns?,
    ): ConfigGenerator = ConfigGenerator(reads, settings, SettingsMapper.buildContext(dns), routing)

    /**
     * The main config of [profile]; throws with the generator's message when it cannot be built. [deferRuleSets]
     * is GeneratorSettings.deferRuleSets, for a start the user let go without its rule-sets. A config that will run
     * leases its bridge ports to [ports] (ConfigGenerator.build). [route] is the routing profile of the profile's group
     * (RouteIdFor, generate.cpp:2834), and the DNS is that very profile's.
     *
     * A custom full config is its own complete core config: neither its group's proxies nor the routing profile are
     * resolved for it, and [route] is ignored when passed.
     */
    fun buildMain(
        profile: ProxyEntity,
        deferRuleSets: Boolean = false,
        ports: PortLease? = null,
        route: RouteProfile? = null,
    ): GeneratedConfig {
        val customFull = (profile.outbound as? Custom)?.isFullConfig() == true
        if (customFull) {
            val reads = object : ProfileProvider {
                override fun get(id: Long): Outbound? = if (id == profile.id) profile.outbound else null
            }
            val generated = generator(
                reads,
                RoutingInput.DEFAULT,
                SettingsMapper.generatorSettings(),
                null,
            ).build(profile.id, ports = ports)
            if (!generated.ok) error(generated.error ?: "config generation failed")
            return generated
        }
        val resolvedRoute = route ?: RouteManager.routeFor(profile.groupId)
        val reads = DatabaseProfiles()
        val group = profileGroup(reads.group(profile.groupId))
        val routing = SettingsMapper.routingInput(resolvedRoute)
        val dns = routing.profile?.activeDns()
        val settings = SettingsMapper.generatorSettings(dns).copy(deferRuleSets = deferRuleSets)
        val generated = generator(reads, routing, settings, dns).build(
            profile.id,
            group?.landingProxyId ?: -1L,
            group?.frontProxyId ?: -1L,
            ports,
            group?.name.orEmpty(),
            profile.groupId,
        )
        if (!generated.ok) error(generated.error ?: "config generation failed")
        return generated
    }

    /**
     * One test config for every candidate at once, each under its own group's landing / front proxy. The DNS is the
     * routing profile the candidates share (a single profile, member or group); only a batch mixing groups with
     * different routing profiles falls back to the global one, since one test box has one DNS section.
     */
    fun buildTest(profileIds: List<Long>, ports: PortLease? = null): GeneratedConfig {
        val reads = DatabaseProfiles()
        val globalRouteId = lazy { RouteManager.resolveRouteId(-1L) }
        val routeByGroup = HashMap<Long, Long>()
        val candidates = profileIds.map { id ->
            val groupId = reads.groupId(id)
            routeByGroup.getOrPut(groupId) { reads.routeIdFor(groupId) { globalRouteId.value } }
            val group = profileGroup(reads.group(groupId))
            TestCandidate(id, group?.landingProxyId ?: -1L, group?.frontProxyId ?: -1L, group?.name.orEmpty())
        }
        val routeIds = routeByGroup.values.toSet()
        val dns = RouteManager.customDns(if (routeIds.size == 1) routeIds.first() else globalRouteId.value)
        return generator(
            reads,
            RoutingInput.DEFAULT,
            SettingsMapper.generatorSettings(dns),
            dns,
        ).buildTest(candidates, ports)
    }

    /**
     * The chain editor's hop test (BuildChainStepTestConfig): the unsaved [hops], top first, behind group [groupId]'s
     * front / landing proxy, with that group's routing-profile DNS; in :bg the core checks every hop as IsValid does.
     */
    fun buildChainStepTest(hops: List<Long>, groupId: Long, ports: PortLease? = null): ChainStepBuild {
        val reads = DatabaseProfiles()
        val group = profileGroup(reads.group(groupId))
        val dns = RouteManager.customDns(reads.routeIdFor(groupId) { RouteManager.resolveRouteId(-1L) })
        val routing = RoutingInput(
            RoutingInput.DEFAULT.profile, RoutingInput.DEFAULT.catalog, memberCheck = SettingsMapper.memberCheck(),
        )
        return generator(reads, routing, SettingsMapper.generatorSettings(dns), dns).buildChainStepTest(
            hops,
            group?.landingProxyId ?: -1L,
            group?.frontProxyId ?: -1L,
            ports,
        )
    }

    /** The landing / front proxy (-1 when unset) and name of a group, null when it does not exist. */
    private fun profileGroup(group: ProxyGroup?): ProfileGroup? {
        if (group == null) return null
        val landing = group.landingProxyId.takeIf { it > 0 } ?: -1L
        val front = group.frontProxyId.takeIf { it > 0 } ?: -1L
        return ProfileGroup(landing, front, group.displayName())
    }
}
