package io.nekohasekai.sagernet.outbound.config

/**
 * The mixed inbound's listen address as a client on this device reaches it. Shared by the config
 * generator (platform HTTP proxy), the root HTTP proxy and eBPF helper, and the app's own HTTP/SOCKS
 * clients so wildcard/LAN/bracketed IPv6 addresses map to the same reachable host everywhere.
 */
object MixedInboundEndpoint {

    const val LOOPBACK = "127.0.0.1"

    fun clientHost(listenAddress: String): String {
        val listen = listenAddress.trim().removePrefix("[").removeSuffix("]")
        if (listen.isEmpty() || listen == "0.0.0.0" || listen == "::" || listen.equals("localhost", ignoreCase = true)) {
            return LOOPBACK
        }
        return listen
    }

    fun isLoopbackHost(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]")
        return h.isEmpty() || h.equals("localhost", ignoreCase = true) || h == "::1" || h.startsWith("127.")
    }
}
