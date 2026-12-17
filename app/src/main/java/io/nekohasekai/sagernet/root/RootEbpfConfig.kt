package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.outbound.config.DnsServers
import io.nekohasekai.sagernet.validation.Validation
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address

/**
 * Builds the minimal sing-box config run inside the root eBPF helper process:
 *   eBPF inbound -> normal sing-box router -> SOCKS5 to the app's local mixed inbound,
 *   with DNS hijacked by the helper's DNS module and resolved through the app proxy
 *   (DoH `detour: proxy`) so queries follow the selected outbound.
 */
object RootEbpfConfig {

    fun build(): String {
        val settings = SettingsMapper.generatorSettings()
        val mixedHost = RootRuntime.mixedHost(settings.inboundAddress)
        val mixedPort = settings.mixedPort
        val directDnsServer = underlyingDnsServer()

        val config = JSONObject()
        config.put("log", JSONObject().put("level", "warn"))
        // Use the core's embedded Mozilla roots: the app_process helper has no Android UI/Context for
        // system-store loading, while DoH still needs a trust store.
        config.put("certificate", JSONObject().put("store", "mozilla"))

        val servers = JSONArray()
        servers.put(JSONObject().put("tag", "dns-direct").put("type", "udp").put("server", directDnsServer))
        val proxyDns = buildProxyDnsServer(settings.remoteDns)
        if (!Validation.ip(proxyDns.getString("server").removePrefix("[").removeSuffix("]")).isEmpty()) {
            proxyDns.put("domain_resolver", "dns-direct")
        }
        proxyDns.put("detour", "proxy")
        servers.put(proxyDns)
        val dns = JSONObject()
            .put("servers", servers)
            .put("rules", JSONArray().put(JSONObject().put("action", "route").put("server", "dns-proxy")))
        config.put("dns", dns)

        // Exclude this app's UID: its normal core dials the proxy servers itself and would otherwise be
        // captured by the root helper's eBPF inbound and forwarded back to its own mixed inbound forever.
        // UID 0 keeps the root helper's own helper sockets outside interception as well.
        val appUid = android.os.Process.myUid()
        val ebpfInbound = JSONObject()
            .put("type", "ebpf")
            .put("tag", "ebpf-in")
            .put("network", JSONArray().put("tcp").put("udp"))
            .put(
                "local",
                JSONObject()
                    .put("enabled", true)
                    .put("data_plane", "cgroup")
                    .put("dns_mode", "hijack")
                    .put("bypass_private_address", true)
                    .put("exclude_uid", JSONArray().put(appUid).put(0))
            )
        config.put("inbounds", JSONArray().put(ebpfInbound))

        val proxyOutbound = JSONObject()
            .put("type", "socks")
            .put("tag", "proxy")
            .put("server", mixedHost)
            .put("server_port", mixedPort)
            .put("version", "5")
        if (settings.mixedAuth) {
            proxyOutbound.put("username", settings.mixedUsername)
            proxyOutbound.put("password", settings.mixedPassword)
        }
        config.put(
            "outbounds",
            JSONArray()
                .put(proxyOutbound)
                .put(JSONObject().put("type", "direct").put("tag", "direct"))
        )

        val route = JSONObject()
        route.put(
            "rules",
            JSONArray()
                .put(JSONObject().put("action", "sniff"))
                .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        )
        route.put("final", "proxy")
        route.put("default_domain_resolver", JSONObject().put("server", "dns-direct"))
        config.put("route", route)
        return config.toString()
    }

    private fun buildProxyDnsServer(remoteText: String): JSONObject {
        val first = DnsServers.splitDnsAddresses(remoteText.ifBlank { "https://8.8.8.8/dns-query" })
            .firstOrNull()?.trim().orEmpty()
        val parsed = DnsServers.parseDnsAddress(first).address
        if (parsed != null && parsed.server.isNotBlank() && parsed.type in setOf("udp", "tcp", "tls", "quic", "https", "h3")) {
            val server = JSONObject()
                .put("tag", "dns-proxy")
                .put("type", parsed.type)
                .put("server", parsed.server)
            if (parsed.port > 0) server.put("server_port", parsed.port)
            if (parsed.path.isNotEmpty()) server.put("path", parsed.path)
            return server
        }
        return JSONObject()
            .put("tag", "dns-proxy")
            .put("type", "https")
            .put("server", "8.8.8.8")
            .put("path", "/dns-query")
    }

    private fun underlyingDnsServer(): String {
        val candidates = ArrayList<String>()
        fun collect(network: android.net.Network?) {
            val n = network ?: return
            runCatching {
                SagerNet.connectivity.getLinkProperties(n)?.dnsServers?.forEach { address ->
                    address.hostAddress?.let { candidates.add(it) }
                }
            }
        }
        collect(SagerNet.underlyingNetwork)
        if (candidates.isEmpty()) {
            runCatching {
                val active = SagerNet.connectivity.activeNetwork
                val capabilities = active?.let { SagerNet.connectivity.getNetworkCapabilities(it) }
                if (capabilities?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) != true) {
                    collect(active)
                }
            }
        }
        val parsed = candidates.mapNotNull { candidate ->
            runCatching { java.net.InetAddress.getByName(candidate.substringBefore('%')) }.getOrNull()
                ?.takeUnless { it.isLoopbackAddress || it.isLinkLocalAddress || it.isAnyLocalAddress }
        }
        val chosen = parsed.firstOrNull { it is Inet4Address } ?: parsed.firstOrNull()
        return chosen?.hostAddress?.substringBefore('%')?.takeIf { it.isNotBlank() } ?: "223.5.5.5"
    }

    private fun String.removeZone(): String = substringBefore('%')
}
