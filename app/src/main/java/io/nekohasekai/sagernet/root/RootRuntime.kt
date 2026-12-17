package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage

/**
 * Lifecycle hook called in :bg after the core connected and before it closes. Applies the
 * configured experimental root capabilities and tears them down cleanly on stop.
 */
object RootRuntime {

    /** The mixed inbound's host as a client on this device can reach it. */
    fun mixedHost(address: String): String {
        val listen = address.trim().removePrefix("[").removeSuffix("]")
        if (listen.isEmpty() || listen == "0.0.0.0" || listen == "::" || listen == "localhost") return "127.0.0.1"
        return listen
    }

    /** Called on Dispatchers.IO; throws with a readable message to fail the service start. */
    fun onServiceConnected() {
        val rootEbpf = DataStore.rootEbpf
        if (rootEbpf) {
            if (DataStore.vpnModeActive) {
                // The system (always-on VPN) started VpnService despite root eBPF mode. Starting the
                // helper would fight the TUN and silently change the selected mode, so fail explicitly.
                throw IllegalStateException(app.getString(R.string.root_ebpf_vpn_conflict))
            }
            RootHelperManager.startEbpfHelper()
        }
        if (DataStore.rootGlobalProxy) {
            if (DataStore.mixedInboundDisabled) {
                throw IllegalStateException("全局 HTTP 代理需要开启 mixed 入站")
            }
            if (DataStore.inboundAuth) {
                throw IllegalStateException("全局 HTTP 代理不支持入站认证，请关闭 mixed 入站认证")
            }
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
    }
}
