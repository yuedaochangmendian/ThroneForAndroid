package io.nekohasekai.sagernet.coui

import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.types.*
import io.nekohasekai.sagernet.ui.profile.DialBlock
import io.nekohasekai.sagernet.ui.profile.MuxBlock
import io.nekohasekai.sagernet.ui.profile.QuicBlock
import io.nekohasekai.sagernet.ui.profile.TlsBlock
import io.nekohasekai.sagernet.ui.profile.TransportBlock
import moe.matsuri.nb4a.proxy.PreferenceBindingManager

/**
 * The Compose protocol editors' binding table: the same [PreferenceBindingManager] definitions the upstream
 * View editors declare in their init blocks, so a Compose form writes/reads the outbound exactly as before.
 * Only the "simple" protocols (no custom unbound hooks / JSON-object members) are covered here; the rest keep
 * the upstream editor activity.
 */
object ProtocolBindings {

    /** The outbound types the Compose editor handles. */
    val SUPPORTED = setOf(
        "shadowsocks", "socks", "http", "vmess", "vless", "trojan", "tuic", "hysteria", "masque",
        "shadowtls", "ssh", "naive", "snell", "direct", "wireguard",
        "anytls", "custom", "chain",
    )

    fun create(type: String): Outbound? = when (type) {
        "shadowsocks" -> Shadowsocks()
        "socks" -> Socks()
        "http" -> Http()
        "vmess" -> Vmess()
        "vless" -> Vless()
        "trojan" -> Trojan()
        "tuic" -> Tuic()
        "hysteria" -> Hysteria().apply { protocol_version = "2" }
        "masque" -> Masque()
        "shadowtls" -> ShadowTls()
        "ssh" -> Ssh()
        "naive" -> Naive()
        "snell" -> Snell()
        "direct" -> Direct()
        "wireguard" -> WireGuard()
        "anytls" -> AnyTls()
        "custom" -> Custom().apply { subtype = Custom.CUSTOM_OUTBOUND }
        "chain" -> Chain()
        else -> null
    }

    /** Fills [pbm] with the type's bindings (mirrors the upstream init blocks). */
    fun bind(type: String, pbm: PreferenceBindingManager) {
        when (type) {
            "shadowsocks" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("method")
                pbm.text("password"); pbm.text("plugin"); pbm.text("plugin_opts"); pbm.bool("uot")
                MuxBlock.bind(pbm)
            }
            "socks" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.bool("useGateway")
                pbm.text("username"); pbm.text("password"); pbm.bool("uot")
            }
            "http" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("username")
                pbm.text("password"); pbm.text("path"); pbm.text("headers")
                TlsBlock.bind(pbm)
            }
            "vmess", "vless", "trojan" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("uuid")
                pbm.text("password"); pbm.int("alter_id"); pbm.text("security"); pbm.text("flow")
                pbm.text("packet_encoding"); pbm.text("network"); pbm.bool("global_padding")
                pbm.bool("authenticated_length")
                TransportBlock.bind(pbm); TlsBlock.bind(pbm); MuxBlock.bind(pbm)
            }
            "tuic" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("uuid")
                pbm.text("password"); pbm.text("congestion_control"); pbm.text("udp_relay_mode")
                pbm.bool("udp_over_stream"); pbm.bool("zero_rtt_handshake"); pbm.text("heartbeat")
                TlsBlock.bind(pbm); QuicBlock.bind(pbm); DialBlock.bindQuicOpener(pbm)
            }
            "hysteria" -> {
                pbm.text("name"); pbm.text("protocol_version"); pbm.text("server"); pbm.int("serverPort")
                pbm.text("server_ports"); pbm.text("hop_interval"); pbm.text("hop_interval_max")
                pbm.text("auth_type"); pbm.text("auth"); pbm.text("password"); pbm.text("obfs_type")
                pbm.text("obfs"); pbm.int("up_mbps"); pbm.int("down_mbps"); pbm.int("min_packet_size")
                pbm.int("max_packet_size"); pbm.text("bbr_profile"); pbm.bool("disable_chrome_parrot")
                pbm.bool("realm_enabled"); pbm.text("realm_server_url"); pbm.text("realm_token")
                pbm.text("realm_id"); pbm.text("realm_stun_servers"); pbm.int("realm_ip_version")
                pbm.bool("realm_port_mapping"); pbm.text("realm_port_mapping_timeout")
                pbm.text("realm_port_mapping_lifetime")
                TlsBlock.bind(pbm); QuicBlock.bind(pbm); DialBlock.bindQuicOpener(pbm)
            }
            "masque" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("private_key")
                pbm.text("peer_public_key"); pbm.text("address"); pbm.int("mtu"); pbm.int("http_version")
                pbm.bool("disable_version_fallback")
                TlsBlock.bind(pbm); QuicBlock.bind(pbm); DialBlock.bindQuicOpener(pbm)
            }
            "shadowtls" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.int("version"); pbm.text("password")
                TlsBlock.bind(pbm)
            }
            "ssh" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("user")
                pbm.text("password"); pbm.text("private_key"); pbm.text("private_key_passphrase")
                pbm.text("host_key"); pbm.text("host_key_algorithms"); pbm.text("client_version")
            }
            "naive" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("username")
                pbm.text("password"); pbm.bool("quic"); pbm.text("congestion_control")
                pbm.int("insecure_concurrency"); pbm.bool("uot")
                pbm.text("tls.server_name"); pbm.text("tls.certificate")
                pbm.tri("tls.fragment", "tls.fragment_unspecified")
                pbm.bool("tls.ech.enabled"); pbm.text("tls.ech.config")
                pbm.text("tls.ech.serverName"); pbm.text("tls.ech.resolver")
            }
            "snell" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.int("version")
                pbm.text("psk"); pbm.text("userkey"); pbm.text("network"); pbm.text("obfs_mode")
                pbm.text("obfs_host"); pbm.text("mode"); pbm.bool("reuse")
            }
            "direct" -> {
                pbm.text("name")
                DialBlock.bind(pbm)
            }
            "wireguard" -> {
                pbm.text("name"); pbm.text("peer.address"); pbm.int("peer.port"); pbm.text("address")
                pbm.text("private_key"); pbm.text("peer.public_key"); pbm.text("peer.pre_shared_key")
                pbm.text("peer.reserved"); pbm.text("peer.persistent_keepalive"); pbm.int("mtu")
                pbm.bool("system"); pbm.int("worker_count"); pbm.text("udp_timeout"); pbm.bool("enable_amnezia")
                for (f in listOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4")) pbm.int(f)
                for (f in listOf(
                    "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5", "header_protection_key",
                    "content_padding_addition", "rekey_after_time", "rekey_timeout", "reject_after_time",
                    "keepalive_timeout", "max_handshake_attempts",
                )) pbm.text(f)
                pbm.bool("random_trailers"); pbm.bool("disable_cookies")
            }
            "anytls" -> {
                pbm.text("name"); pbm.text("server"); pbm.int("serverPort"); pbm.text("password")
                pbm.text("idle_session_check_interval"); pbm.text("idle_session_timeout")
                pbm.int("min_idle_session"); pbm.text("client_metadata")
                TlsBlock.bind(pbm)
            }
            "custom" -> {
                pbm.text("name"); pbm.text("subtype"); pbm.text("config", io.nekohasekai.sagernet.Key.SERVER_CONFIG)
            }
            "chain" -> {
                pbm.text("name")
            }
        }
    }

    /** Extra cache writes/reads the View editor did outside its bindings (unbound hooks). */
    fun writeUnbound(type: String, ob: Outbound) {
        val store = DataStore.profileCacheStore
        when (type) {
            "anytls" -> (ob as AnyTls).client_metadata = (ob as AnyTls).client_metadata
            "chain" -> store.putString("chainProxyIds", (ob as Chain).list.joinToString(","))
            else -> {}
        }
    }

    fun readUnbound(type: String, ob: Outbound) {
        val store = DataStore.profileCacheStore
        when (type) {
            "anytls" -> (ob as AnyTls).client_metadata = ob.client_metadata.trim()
            "chain" -> (ob as Chain).list = ArrayList(
                store.getString("chainProxyIds").orEmpty().split(",").mapNotNull { it.trim().toLongOrNull() }
            )
            else -> {}
        }
    }

    /** The preference XML resource for the type's row layout. */
    fun xmlRes(type: String): Int = when (type) {
        "shadowsocks" -> io.nekohasekai.sagernet.R.xml.shadowsocks_preferences
        "socks" -> io.nekohasekai.sagernet.R.xml.socks_preferences
        "http" -> io.nekohasekai.sagernet.R.xml.http_preferences
        "vmess", "vless", "trojan" -> io.nekohasekai.sagernet.R.xml.standard_v2ray_preferences
        "tuic" -> io.nekohasekai.sagernet.R.xml.tuic_preferences
        "hysteria" -> io.nekohasekai.sagernet.R.xml.hysteria_preferences
        "masque" -> io.nekohasekai.sagernet.R.xml.masque_preferences
        "shadowtls" -> io.nekohasekai.sagernet.R.xml.shadowtls_preferences
        "ssh" -> io.nekohasekai.sagernet.R.xml.ssh_preferences
        "naive" -> io.nekohasekai.sagernet.R.xml.naive_preferences
        "snell" -> io.nekohasekai.sagernet.R.xml.snell_preferences
        "direct" -> io.nekohasekai.sagernet.R.xml.direct_preferences
        "wireguard" -> io.nekohasekai.sagernet.R.xml.wireguard_preferences
        "anytls" -> io.nekohasekai.sagernet.R.xml.anytls_preferences
        "custom" -> io.nekohasekai.sagernet.R.xml.custom_preferences
        "chain" -> io.nekohasekai.sagernet.R.xml.chain_preferences
        else -> 0
    }
}
