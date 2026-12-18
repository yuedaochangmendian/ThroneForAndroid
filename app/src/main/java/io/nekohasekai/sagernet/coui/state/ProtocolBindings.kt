package io.nekohasekai.sagernet.coui.state

import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.common.Ech
import io.nekohasekai.sagernet.outbound.common.MUX_CUSTOM
import io.nekohasekai.sagernet.outbound.common.QuicChecks
import io.nekohasekai.sagernet.outbound.common.certificatePinsFromHex
import io.nekohasekai.sagernet.outbound.common.splitCipherSuites
import io.nekohasekai.sagernet.outbound.config.DnsServers
import io.nekohasekai.sagernet.outbound.types.*
import io.nekohasekai.sagernet.ui.profile.DialBlock
import io.nekohasekai.sagernet.ui.profile.MuxBlock
import io.nekohasekai.sagernet.ui.profile.QuicBlock
import io.nekohasekai.sagernet.ui.profile.TlsBlock
import io.nekohasekai.sagernet.ui.profile.TransportBlock
import io.nekohasekai.sagernet.ui.profile.headerLines
import io.nekohasekai.sagernet.validation.CommonChecks
import io.nekohasekai.sagernet.validation.Empty
import io.nekohasekai.sagernet.validation.Validation
import io.nekohasekai.sagernet.validation.vtr
import io.nekohasekai.sagernet.matsuri.proxy.PreferenceBindingManager

/**
 * The Compose protocol editors' binding table: the same [PreferenceBindingManager] definitions the upstream
 * View editors declare in their init blocks, so a Compose form writes/reads the outbound exactly as before.
 * Only the "simple" protocols (no custom unbound hooks / JSON-object members) are covered here; the rest keep
 * the upstream editor activity.
 */
object ProtocolBindings {

    /** The outbound types the Compose editor handles, in the order the add-profile picker shows them. */
    val supportedTypes: List<String> = listOf(
        "shadowsocks", "vmess", "vless", "trojan", "hysteria", "tuic", "anytls", "shadowtls", "ssh",
        "naive", "snell", "wireguard", "direct", "masque", "socks", "http", "chain", "custom",
    )

    /** The outbound types the Compose editor handles. */
    val SUPPORTED: Set<String> = supportedTypes.toSet()

    /** The localized display name of an outbound type (falls back to the raw type when unknown). */
    fun label(type: String): String = when (type) {
        "shadowsocks" -> "Shadowsocks"
        "socks" -> "SOCKS"
        "http" -> "HTTP"
        "vmess" -> "VMess"
        "vless" -> "VLESS"
        "trojan" -> "Trojan"
        "tuic" -> "TUIC"
        "hysteria" -> "Hysteria"
        "masque" -> "MASQUE"
        "shadowtls" -> "ShadowTLS"
        "ssh" -> "SSH"
        "naive" -> "Naïve"
        "snell" -> "Snell"
        "direct" -> "Direct"
        "wireguard" -> "WireGuard"
        "anytls" -> "AnyTLS"
        "chain" -> "Chain"
        "custom" -> "Custom"
        else -> type
    }

    /** The string resource for the type's display name; 0 when the type has no localized label. */
    fun labelRes(type: String): Int = when (type) {
        "shadowsocks" -> R.string.action_shadowsocks
        "socks" -> R.string.action_socks
        "http" -> R.string.action_http
        "vmess" -> R.string.action_vmess
        "vless" -> R.string.action_vless
        "trojan" -> R.string.action_trojan
        "tuic" -> R.string.action_tuic
        "hysteria" -> R.string.action_hysteria
        "masque" -> R.string.action_masque
        "shadowtls" -> R.string.action_shadowtls
        "ssh" -> R.string.action_ssh
        "naive" -> R.string.action_naive
        "snell" -> R.string.action_snell
        "direct" -> R.string.action_direct
        "wireguard" -> R.string.action_wireguard
        "anytls" -> R.string.action_anytls
        "chain" -> R.string.protocol_chain
        "custom" -> R.string.protocol_custom
        else -> 0
    }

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
                pbm.text("name"); pbm.text("subtype"); pbm.text("config", Key.SERVER_CONFIG)
            }
            "chain" -> {
                pbm.text("name")
            }
        }
    }

    private val TLS_BIND_TYPES = setOf(
        "http", "vmess", "vless", "trojan", "tuic", "hysteria", "masque", "shadowtls", "anytls",
    )
    private val ECH_TYPES = setOf(
        "http", "vmess", "vless", "trojan", "tuic", "hysteria", "shadowtls", "naive", "anytls",
    )
    private val UTLS_TYPES = setOf(
        "http", "vmess", "vless", "trojan", "masque", "shadowtls", "anytls",
    )
    private val VMESS_FAMILY = setOf("vmess", "vless", "trojan")
    // Hysteria and TUIC have no tls.handshake_timeout row, so the View form skips it there too.
    private val TLS_TIMEOUT_TYPES = setOf("anytls", "http", "masque", "shadowtls", "vmess", "vless", "trojan")

    private fun headersText(headers: List<String>): String =
        headers.chunked(2).joinToString("\n") { if (it.size == 2) "${it[0]}=\"${it[1]}\"" else "\"${it[0]}\"" }

    private fun tuicIdentifier(value: String, choices: List<String>): String {
        val text = value.trim().replace(' ', '_')
        if (text.isEmpty()) return ""
        // Known values are canonicalized; an unknown value is kept as entered so validation flags it instead of
        // silently rewriting it to the empty/default value.
        return choices.firstOrNull { it.equals(text, ignoreCase = true) } ?: value.trim()
    }

    /**
     * The View editor's init-side cache normalizations: rows whose displayed value differs from the model field,
     * plus the derived TLS cache flags the upstream setup hooks maintain.
     */
    fun writeUnbound(type: String, ob: Outbound) {
        val store = DataStore.profileCacheStore
        when (type) {
            "socks" -> {
                val socks = ob as Socks
                store.putString("version", if (socks.version != 4) "5" else if (socks.socks4a) "4a" else "4")
            }
            "naive" -> store.putString("extra_headers", headersText((ob as Naive).extra_headers))
            "chain" -> store.putString("chainProxyIds", (ob as Chain).list.joinToString(","))
            "hysteria" -> {
                val hysteria = ob as Hysteria
                val obfsType = hysteria.obfs_type.trim()
                val known = hysteriaObfsTypes.firstOrNull { it.equals(obfsType, ignoreCase = true) }
                store.putString(
                    "obfs_type",
                    when {
                        obfsType.isEmpty() -> ""
                        // Without a password the obfs block is off, as the View editor opens it.
                        hysteria.obfs.isEmpty() && known != null -> ""
                        known != null -> known
                        // Unknown values stay as entered: the validator reports them instead of a silent rewrite.
                        else -> obfsType
                    },
                )
            }
            "tuic" -> {
                val tuic = ob as Tuic
                store.putString("congestion_control", tuicIdentifier(tuic.congestion_control, ccAlgorithms))
                store.putString("udp_relay_mode", tuicIdentifier(tuic.udp_relay_mode, listOf("native", "quic")))
            }
            else -> {}
        }
        if (type in VMESS_FAMILY && store.getString("transport.type").isNullOrEmpty()) {
            store.putString("transport.type", "tcp")
        }
        if (type in TLS_BIND_TYPES) {
            if (ob.mustTls()) store.putBoolean("tls.enabled", true)
            val tls = ob.getTls()
            if (type in UTLS_TYPES) store.putBoolean("tls.utls.enabled", tls.utls.fingerPrint.isNotEmpty())
        }
        if (type in ECH_TYPES) {
            val ech = ob.getTls().ech
            store.putString("tls.ech.queryTarget", ech.queryTarget())
            val configLines = ech.config.map { it.trim() }.filter { it.isNotEmpty() }
            store.putString("tls.ech.config", Ech.normalizeConfig(configLines).joinToString("\n"))
        }
    }

    /**
     * The View editor's serialize-side normalizations: values the bindings lose, and the text-format hooks
     * (cipher suites, certificate pins, ECH target/config, address prefixes) run after reading the cache back.
     */
    fun readUnbound(type: String, ob: Outbound) {
        val store = DataStore.profileCacheStore
        when (type) {
            "socks" -> {
                val socks = ob as Socks
                val selected = store.getString("version").orEmpty().trim()
                socks.version = if (selected.startsWith("4")) 4 else 5
                socks.socks4a = selected == "4a"
            }
            "naive" -> {
                val naive = ob as Naive
                val text = store.getString("extra_headers").orEmpty()
                if (text.trim() != headersText(naive.extra_headers).trim()) {
                    naive.extra_headers = ArrayList(CommonChecks.parseHeaderPairs(text.replace('\n', ' ')))
                }
            }
            "anytls" -> (ob as AnyTls).client_metadata = ob.client_metadata.trim()
            "chain" -> (ob as Chain).list = ArrayList(
                store.getString("chainProxyIds").orEmpty().split(",").mapNotNull { it.trim().toLongOrNull() }
            )
            "wireguard" -> {
                val wireGuard = ob as WireGuard
                WireGuardChecks.wireguardReserved(
                    store.getString("peer.reserved").orEmpty().replace('\n', ','),
                    wireGuard.peer.reserved,
                )
                wireGuard.address = wireGuard.address.flatMapTo(ArrayList()) { it.split(',') }
                wireGuard.fixAddress()
            }
            "masque" -> {
                val masque = ob as Masque
                masque.address = Masque.hostPrefixed(masque.address.flatMap { it.replace(" ", "").split(',') })
            }
            else -> {}
        }
        if (ob.mustTls()) ob.getTls().enabled = true
        if (type in TLS_BIND_TYPES) {
            val tls = ob.getTls()
            if (type in UTLS_TYPES) tls.utls.enabled = tls.utls.fingerPrint.isNotEmpty()
            tls.handshake_timeout = tls.handshake_timeout.trim()
            store.getString("tls.cipher_suites")?.let {
                tls.cipher_suites = splitCipherSuites(it.replace('\n', ':'))
            }
            store.getString("tls.certificate_sha256")?.let {
                tls.certificate_sha256 = certificatePinsFromHex(it.split('\n'))
            }
            store.getString("tls.certificate_public_key_sha256")?.let {
                tls.certificate_public_key_sha256 = certificatePinsFromHex(it.split('\n'))
            }
        }
        if (type in ECH_TYPES) {
            val ech = ob.getTls().ech
            store.getString("tls.ech.queryTarget")?.let { ech.setQueryTarget(it) }
            store.getString("tls.ech.config")?.let { raw ->
                val lines = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                ech.config = Ech.normalizeConfig(lines)
            }
        }
    }

    /** Rows the upstream View screens edit with multilineInput (one item per line / PEM blocks). */
    fun isMultiline(type: String, key: String): Boolean = when (key) {
        "headers", "transport.headers", "extra_headers", "host_key", "host_key_algorithms",
        "address", "peer.reserved", "server_ports", "realm_stun_servers",
        "tls.alpn", "tls.certificate", "tls.certificate_sha256", "tls.certificate_public_key_sha256",
        "tls.ech.config", "tls.cipher_suites",
        -> true
        "private_key" -> type == "ssh"
        else -> false
    }

    /**
     * Blocking errors from the View screens' bindValidation rules over the raw cache text: values the bindings
     * would turn into 0/empty before the model's own Validate sees them. Runs after [readUnbound]; warnings
     * (Socks auth, Snell mode, mux custom ranges, ECH resolver lookup) are not repeated here because the COUI
     * editor only gates on errors.
     */
    fun validationError(type: String, ob: Outbound): String? {
        val store = DataStore.profileCacheStore
        fun raw(key: String) = store.getString(key).orEmpty()
        val intMax = Int.MAX_VALUE.toLong()

        val transportType = if (ob.hasTransport()) ob.getTransport().type else ""
        if (type in TLS_TIMEOUT_TYPES && (ob.mustTls() || ob.getTls().enabled) && transportType != "quic") {
            Validation.duration(raw("tls.handshake_timeout")).let { if (it.isNotEmpty()) return it }
        }
        if (ob.hasTransport()) {
            if (transportType == "ws" || transportType == "http" || transportType == "httpupgrade") {
                headerLines(raw("transport.headers")).let { if (it.isNotEmpty()) return it }
            }
            if (transportType == "ws") {
                Validation.int(raw("transport.max_early_data"), 0, intMax).let { if (it.isNotEmpty()) return it }
            }
        }
        if (ob.hasQuic()) {
            Validation.int(raw("quic.max_concurrent_streams"), 0, intMax).let { if (it.isNotEmpty()) return it }
            QuicChecks.quicInitialPacketSize(raw("quic.initial_packet_size")).let { if (it.isNotEmpty()) return it }
        }
        when (type) {
            "anytls" -> {
                Validation.int(raw("min_idle_session"), 0, intMax).let { if (it.isNotEmpty()) return it }
                AnyTlsChecks.anyTlsClientMetadata(raw("client_metadata")).let { if (it.isNotEmpty()) return it }
            }
            "hysteria" -> {
                val hysteria = ob as Hysteria
                if (hysteria.protocol_version.trim() == "2") {
                    val obfsType = raw("obfs_type").trim()
                    if (obfsType.isNotEmpty()) {
                        Validation.oneOf(obfsType, hysteriaObfsTypes, Empty.Allowed, ignoreCase = true)
                            .let { if (it.isNotEmpty()) return it }
                    }
                }
                for (key in listOf("up_mbps", "down_mbps")) {
                    Validation.int(raw(key), 0, intMax).let { if (it.isNotEmpty()) return it }
                }
                val v2 = hysteria.protocol_version.trim() == "2"
                val gecko = v2 && raw("obfs_type").trim().equals("gecko", ignoreCase = true)
                if (gecko) {
                    for (key in listOf("min_packet_size", "max_packet_size")) {
                        val text = raw(key).trim()
                        val message = if (raw("obfs").isNotEmpty() && text.toIntOrNull() != null) ""
                        else Validation.int(text, 0, 2048)
                        if (message.isNotEmpty()) return message
                    }
                }
                if (v2 && hysteria.realm_enabled) {
                    Validation.url(raw("realm_server_url"), listOf("http", "https")).let { if (it.isNotEmpty()) return it }
                    for (line in raw("realm_stun_servers").split('\n')) {
                        val text = line.trim()
                        if (text.isEmpty()) continue
                        Validation.hostPort(text, false).let { if (it.isNotEmpty()) return it }
                    }
                    Validation.duration(raw("realm_port_mapping_timeout")).let { if (it.isNotEmpty()) return it }
                    Validation.duration(raw("realm_port_mapping_lifetime")).let { if (it.isNotEmpty()) return it }
                }
            }
            "masque" -> Validation.int(raw("mtu"), 0, intMax).let { if (it.isNotEmpty()) return it }
            "tuic" -> {
                // Unknown values are preserved in the store (see tuicIdentifier); report them here. The model's own
                // Validate checks congestion_control too, but not udp_relay_mode.
                val relay = raw("udp_relay_mode").trim()
                if (relay.isNotEmpty()) {
                    Validation.oneOf(relay, listOf("native", "quic"), Empty.Allowed, ignoreCase = true)
                        .let { if (it.isNotEmpty()) return it }
                }
                val congestion = raw("congestion_control").trim()
                if (congestion.isNotEmpty()) {
                    Validation.oneOf(congestion, ccAlgorithms, Empty.Allowed, ignoreCase = true)
                        .let { if (it.isNotEmpty()) return it }
                }
            }
            "chain" -> {
                val tokens = raw("chainProxyIds").split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (tokens.isEmpty()) return vtr(R.string.validation_chain_empty)
                val ids = ArrayList<Long>(tokens.size)
                for (token in tokens) {
                    val id = token.toLongOrNull() ?: return vtr(R.string.chain_step_hop_missing)
                    ids.add(id)
                }
                if (ids.size != ids.distinct().size) {
                    val duplicate = ids.first { id -> ids.count { it == id } > 1 }
                    return vtr(
                        R.string.validation_route_issue_value,
                        vtr(R.string.validation_chain_hops), duplicate.toString(), vtr(R.string.iplist_duplicate),
                    )
                }
                for ((i, id) in ids.withIndex()) {
                    val hop = ProfileManager.getProfile(id) ?: return vtr(R.string.chain_step_hop_missing)
                    if (hop.type == "chain" || hop.outbound is Chain) {
                        return vtr(R.string.validation_chain_hop_chain, i + 1)
                    }
                    val hopOutbound = hop.outbound
                    if (hopOutbound.invalid) return vtr(R.string.chain_step_hop_missing)
                    if ((hopOutbound as? Custom)?.isFullConfig() == true) {
                        return vtr(R.string.validation_chain_custom_full_config)
                    }
                }
            }
            "naive" -> {
                val naive = ob as Naive
                val text = raw("extra_headers")
                val unchangedPairs = text.trim() == headersText(naive.extra_headers).trim() && naive.extra_headers.size % 2 == 0
                if (!unchangedPairs) {
                    NaiveChecks.naiveExtraHeaders(text.replace('\n', ' ')).let { if (it.isNotEmpty()) return it }
                }
                Validation.int(raw("insecure_concurrency"), 0, intMax).let { if (it.isNotEmpty()) return it }
            }
            "vmess" -> Validation.int(raw("alter_id"), Int.MIN_VALUE.toLong(), intMax).let { if (it.isNotEmpty()) return it }
            "wireguard" -> {
                WireGuardChecks.wireguardReserved(raw("peer.reserved").replace('\n', ',')).let { if (it.isNotEmpty()) return it }
                Validation.int(raw("mtu"), 0, intMax).let { if (it.isNotEmpty()) return it }
                Validation.int(raw("worker_count"), 0, intMax).let { if (it.isNotEmpty()) return it }
                if (store.getBoolean("enable_amnezia", false)) {
                    for (key in listOf("jc", "jmin", "jmax")) {
                        Validation.int(raw(key), 0, intMax).let { if (it.isNotEmpty()) return it }
                    }
                    for ((i, key) in listOf("s1", "s2", "s3", "s4").withIndex()) {
                        Validation.int(raw(key), 0, WireGuardChecks.AMNEZIA_PADDING_MAX[i]).let { if (it.isNotEmpty()) return it }
                    }
                }
            }
        }
        return null
    }

    /** Non-blocking form warnings from the View screens, shown before saving like the model's Validation warnings. */
    fun validationWarnings(type: String, ob: Outbound): List<String> {
        val store = DataStore.profileCacheStore
        fun raw(key: String) = store.getString(key).orEmpty()
        val warnings = ArrayList<String>()

        if (type in ECH_TYPES) {
            val target = Ech()
            target.setQueryTarget(raw("tls.ech.queryTarget"))
            if (target.resolver.isNotEmpty()) {
                val parsed = DnsServers.parseDnsAddress(target.resolver)
                val address = parsed.address
                val message = when {
                    address == null -> parsed.why
                    address.type == "dhcp" -> vtr(R.string.validation_ech_resolver_dhcp)
                    else -> ""
                }
                if (message.isNotEmpty()) warnings.add(message)
            }
        }
        if (ob.hasMux() && raw("multiplex.enabled") == MUX_CUSTOM.toString()) {
            val brutal = store.getBoolean("multiplex.brutal.enabled", false)
            val connections = raw("multiplex.mode") == "max_connections"
            fun count(key: String) {
                Validation.int(raw(key).trim(), 1, Int.MAX_VALUE.toLong(), Empty.Required)
                    .let { if (it.isNotEmpty()) warnings.add(it) }
            }
            if (brutal) {
                count("multiplex.brutal.up_mbps")
                count("multiplex.brutal.down_mbps")
            } else if (connections) {
                count("multiplex.max_connections")
                Validation.int(raw("multiplex.min_streams").trim(), 0, Int.MAX_VALUE.toLong())
                    .let { if (it.isNotEmpty()) warnings.add(it) }
            } else {
                count("multiplex.max_streams")
            }
        }
        when (type) {
            "socks" -> {
                val socks = ob as Socks
                SocksChecks.socksAuth(socks.version, raw("username").trim(), raw("password"))
                    .let { if (it.isNotEmpty()) warnings.add(it) }
            }
            "snell" -> {
                if ((ob as Snell).version == 6) {
                    SnellChecks.snellModeWarning(raw("mode")).let { if (it.isNotEmpty()) warnings.add(it) }
                }
            }
            "naive" -> {
                val naive = ob as Naive
                NaiveChecks.naiveExtraHeaderNames(naive.extra_headers).let { if (it.isNotEmpty()) warnings.add(it) }
            }
            "hysteria" -> {
                val hysteria = ob as Hysteria
                if (hysteria.protocol_version.trim() == "2" && raw("obfs_type").trim().isNotEmpty() && raw("obfs").isEmpty()) {
                    warnings.add(vtr(R.string.validation_hysteria_obfs_password))
                }
            }
        }
        return warnings
    }

    /** The preference XML resource for the type's row layout. */
    fun xmlRes(type: String): Int = when (type) {
        "shadowsocks" -> R.xml.shadowsocks_preferences
        "socks" -> R.xml.socks_preferences
        "http" -> R.xml.http_preferences
        "vmess", "vless", "trojan" -> R.xml.standard_v2ray_preferences
        "tuic" -> R.xml.tuic_preferences
        "hysteria" -> R.xml.hysteria_preferences
        "masque" -> R.xml.masque_preferences
        "shadowtls" -> R.xml.shadowtls_preferences
        "ssh" -> R.xml.ssh_preferences
        "naive" -> R.xml.naive_preferences
        "snell" -> R.xml.snell_preferences
        "direct" -> R.xml.direct_preferences
        "wireguard" -> R.xml.wireguard_preferences
        "anytls" -> R.xml.anytls_preferences
        "custom" -> R.xml.custom_preferences
        "chain" -> R.xml.chain_preferences
        else -> 0
    }
}
