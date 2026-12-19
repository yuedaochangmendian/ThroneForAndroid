package io.nekohasekai.sagernet.root

import android.os.Handler
import android.os.Looper
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.outbound.config.GeneratorSettings
import io.nekohasekai.sagernet.outbound.config.MixedInboundEndpoint
import io.nekohasekai.sagernet.outbound.types.Custom

/**
 * Lifecycle hook called in :bg after the core connected and before it closes. Applies the
 * configured experimental root capabilities and tears them down cleanly on stop.
 */
object RootRuntime {

    /** The mixed inbound's host as a client on this device can reach it. */
    fun mixedHost(address: String): String = MixedInboundEndpoint.clientHost(address)

    /** Non-null when the global HTTP proxy cannot be applied faithfully (reason for the user). */
    fun globalProxyConflict(): String? {
        if (DataStore.mixedInboundDisabled) {
            return app.getString(R.string.root_global_proxy_requires_mixed)
        }
        if (DataStore.inboundAuth) {
            return app.getString(R.string.root_global_proxy_no_auth)
        }
        // Independent eBPF mode keeps apps out of the proxy by UID; a device-wide system proxy would route
        // those very apps through the mixed inbound anyway, so the two cannot be combined.
        if (DataStore.rootEbpf) {
            return app.getString(R.string.root_global_proxy_ebpf_conflict)
        }
        // Android's global http_proxy is system-wide: it cannot honor the per-app include/exclude
        // list or a VPN-proxy bypass list. Refuse instead of silently proxying apps that should bypass.
        if (DataStore.proxyApps && GeneratorSettings.splitLines(DataStore.individual).isNotEmpty()) {
            return app.getString(R.string.root_global_proxy_per_app_conflict)
        }
        if (GeneratorSettings.splitLines(DataStore.httpProxyBypass).isNotEmpty()) {
            return app.getString(R.string.root_global_proxy_bypass_conflict)
        }
        return null
    }

    /** True when the running profile is a custom full config, which bypasses every generated inbound/policy. */
    fun runningCustomFullConfig(): Boolean {
        val id = DataStore.currentProfile.takeIf { it > 0L } ?: DataStore.selectedProxy
        if (id <= 0L) return false
        val profile = runCatching { SagerDatabase.proxyDao.getById(id) }.getOrNull() ?: return false
        return (profile.outbound as? Custom)?.isFullConfig() == true
    }

    /**
     * Validates the root capability settings without starting anything. Called before the core is initialized and
     * again on [onServiceConnected], so conflicting options fail before a core/mixed inbound starts listening.
     * Called on Dispatchers.IO; throws with a readable message to fail the service start.
     */
    fun preflight(profile: ProxyEntity? = null) {
        val rootEbpf = DataStore.rootEbpf
        val rootAutoRedirect = DataStore.rootAutoRedirect && DataStore.vpnModeActive
        val rootGlobalProxy = DataStore.rootGlobalProxy
        val customFull = if (profile != null) {
            (profile.outbound as? Custom)?.isFullConfig() == true
        } else {
            runningCustomFullConfig()
        }
        if ((rootEbpf || rootAutoRedirect || rootGlobalProxy) && customFull) {
            throw IllegalStateException(app.getString(R.string.root_custom_config_unsupported))
        }
        if (rootEbpf && rootGlobalProxy) {
            // Checked before any root probe: the combination is never valid, so nothing should wait for su first.
            throw IllegalStateException(app.getString(R.string.root_global_proxy_ebpf_conflict))
        }
        // Fail before the core starts when no root backend exists instead of after the service is
        // already Connected and the helper can no longer start.
        val needsRootSu = rootEbpf || rootAutoRedirect
        if (needsRootSu) {
            RootShell.requireRootSu()
        }
        if (rootGlobalProxy) {
            // A cached none/timed-out probe may predate the root/rish grant: confirm with a fresh probe. A cached
            // ROOT/RISH answer is trusted until its TTL, so a start does not pay for a second probe.
            var availability = RootShell.probe()
            if (availability.kind == RootShell.Kind.NONE) {
                availability = RootShell.probe(force = true)
            }
            if (availability.kind == RootShell.Kind.NONE) {
                throw IllegalStateException(
                    if (availability.timedOut) {
                        app.getString(R.string.root_su_probe_timeout)
                    } else {
                        app.getString(R.string.root_status_none)
                    }
                )
            }
        }
        if (rootEbpf) {
            if (DataStore.vpnModeActive) {
                // The system (always-on VPN) started VpnService despite root eBPF mode. Starting the
                // helper would fight the TUN and silently change the selected mode, so fail explicitly.
                throw IllegalStateException(app.getString(R.string.root_ebpf_vpn_conflict))
            }
            // The helper forwards through SOCKS into mixed-in: package/process, inbound and source
            // conditions of the active route profile can no longer be evaluated for the true app.
            // A route that cannot be read is not "no rules": fail closed rather than route silently wrong.
            val route = if (profile != null) {
                try {
                    RouteManager.routeFor(profile.groupId)
                } catch (e: Throwable) {
                    throw IllegalStateException(app.getString(R.string.root_ebpf_route_unreadable), e)
                }
            } else {
                val runningId = DataStore.runningRouteId
                if (runningId > 0L) {
                    try {
                        RouteManager.get(runningId)
                    } catch (e: Throwable) {
                        throw IllegalStateException(app.getString(R.string.root_ebpf_route_unreadable), e)
                    }
                } else {
                    null
                }
            }
            val problems = RootEbpfCompatibility.problems(route)
            if (problems.isNotEmpty()) {
                val summary = problems.take(3).joinToString("; ") { problem ->
                    "${problem.ruleLabel} (${problem.fields.joinToString(", ")})"
                }
                throw IllegalStateException(app.getString(R.string.root_ebpf_unsupported_rules, summary))
            }
        }
        if (rootGlobalProxy) globalProxyConflict()?.let { throw IllegalStateException(it) }
    }

    /** Called on Dispatchers.IO; throws with a readable message to fail the service start. */
    fun onServiceConnected() {
        preflight()
        val rootEbpf = DataStore.rootEbpf
        val rootGlobalProxy = DataStore.rootGlobalProxy
        if (rootEbpf) {
            RootHelperManager.startEbpfHelper { detail ->
                val message = if (detail.isBlank()) {
                    app.getString(R.string.root_ebpf_helper_exited)
                } else {
                    app.getString(R.string.root_ebpf_helper_exited_detail, detail)
                }
                Logs.w("root-ebpf: $message")
                reportServiceFailure(message)
            }
        }
        if (rootGlobalProxy) {
            val host = mixedHost(DataStore.inboundAddress.ifBlank { SettingsRegistry.LOOPBACK_ADDRESS })
            RootProxyManager.enable(host, DataStore.inboundSocksPort).getOrThrow()
        } else {
            // Clean up a proxy left by an earlier crash/disabled toggle. Always safe: no-op unless
            // our state exists, and root eBPF mode must not keep a stale global proxy around.
            RootProxyManager.restoreQuietly()
        }
    }

    /** Called on Dispatchers.IO before the core/mixed inbound closes. */
    fun onServiceStopping() {
        runCatching { RootHelperManager.stopEbpfHelper() }
            .onFailure { Logs.w("root eBPF stop: ${it.readableMessage}") }
        runCatching { RootProxyManager.restore() }
            .onFailure { Logs.w("root proxy restore: ${it.readableMessage}") }
            .getOrNull()?.exceptionOrNull()?.let { Logs.w("root proxy restore: ${it.readableMessage}") }
    }

    /**
     * Called from the Go core's auto_redirect helper supervisor goroutine when the root helper
     * exited without a Close request: stop the running service with a readable reason instead of
     * leaving it Connected with no data path.
     */
    fun reportAutoRedirectHelperExit(detail: String) {
        val message = if (detail.isBlank()) {
            app.getString(R.string.root_auto_redirect_helper_exited)
        } else {
            app.getString(R.string.root_auto_redirect_helper_exited_detail, detail)
        }
        Logs.w("root-auto-redirect: $message")
        reportServiceFailure(message)
    }

    private fun reportServiceFailure(message: String) {
        // stopRunner touches the Service/notification: marshal from the watcher thread.
        Handler(Looper.getMainLooper()).post {
            val service = DataStore.baseService
            if (service != null && DataStore.serviceState.canStop) {
                DataStore.serviceError = message
                service.stopRunner(false, message)
            } else if (service == null && DataStore.serviceState.started) {
                DataStore.serviceError = message
            }
        }
    }
}
