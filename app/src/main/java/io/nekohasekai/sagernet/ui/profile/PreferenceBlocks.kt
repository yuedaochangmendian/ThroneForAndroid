package io.nekohasekai.sagernet.ui.profile

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.matsuri.proxy.CustomRows
import io.nekohasekai.sagernet.matsuri.proxy.PreferenceBindingManager
import io.nekohasekai.sagernet.outbound.common.MuxSettings
import io.nekohasekai.sagernet.validation.Validation
import io.nekohasekai.sagernet.validation.vtr

/**
 * The protocol-editor bindings shared with the COUI editors. The View preference screens that used to set up
 * these blocks were removed; the bind functions below are the single definition the Compose forms mirror.
 */
object TlsBlock {
    fun bind(pbm: PreferenceBindingManager, prefix: String = "tls") {
        pbm.bool("$prefix.enabled")
        pbm.bool("$prefix.disable_sni")
        pbm.text("$prefix.server_name")
        pbm.bool("$prefix.insecure")
        pbm.text("$prefix.alpn")
        pbm.text("$prefix.handshake_timeout")
        pbm.text("$prefix.min_version")
        pbm.text("$prefix.max_version")
        pbm.text("$prefix.cipher_suites")
        pbm.text("$prefix.certificate")
        pbm.text("$prefix.certificate_path")
        pbm.text("$prefix.certificate_sha256")
        pbm.text("$prefix.certificate_public_key_sha256")
        pbm.tri("$prefix.fragment", "$prefix.fragment_unspecified")
        pbm.text("$prefix.fragment_fallback_delay")
        pbm.bool("$prefix.record_fragment")
        // never emitted (D8) and not on screen, bound so imported values round-trip
        pbm.tri("$prefix.spoof_enabled", "$prefix.spoof_unspecified")
        pbm.text("$prefix.spoof")
        pbm.text("$prefix.spoof_method")
        pbm.tri("$prefix.tls_tricks", "$prefix.tls_tricks_unspecified")
        // cache value kept equal to fingerPrint.isNotEmpty() by setup, see utlsMenu
        pbm.bool("$prefix.utls.enabled")
        pbm.text("$prefix.utls.fingerPrint")
        pbm.bool("$prefix.reality.enabled")
        pbm.text("$prefix.reality.public_key")
        pbm.text("$prefix.reality.short_id")
        pbm.bool("$prefix.ech.enabled")
        pbm.text("$prefix.ech.config")
        pbm.text("$prefix.ech.config_path")
        // no rows of their own: both are edited through the ech.queryTarget row, see echInputs
        pbm.text("$prefix.ech.serverName")
        pbm.text("$prefix.ech.resolver")
    }
}

/**
 * The sing-box multiplex block (`multiplex.*`), shared by shadowsocks, vmess, vless and trojan.
 */
object MuxBlock {
    const val MODE_STREAMS = "max_streams"
    const val MODE_CONNECTIONS = "max_connections"

    fun bind(pbm: PreferenceBindingManager, prefix: String = "multiplex") {
        pbm.muxState(prefix, Rows(prefix))
    }

    /** MuxSettingsWidget::setSettings / settings (MuxSettingsWidget.cpp:114-139): a count of 0 shows blank, min_streams as a number. */
    private class Rows(private val prefix: String) : CustomRows<MuxSettings> {
        private val store get() = DataStore.profileCacheStore

        private fun positive(value: Int) = if (value > 0) value.toString() else ""

        private fun number(key: String) = store.getString("$prefix.$key")?.trim()?.toIntOrNull() ?: 0

        override fun write(settings: MuxSettings) {
            store.putString("$prefix.protocol", settings.protocol)
            store.putString("$prefix.mode", if (settings.by_connections) MODE_CONNECTIONS else MODE_STREAMS)
            store.putString("$prefix.max_streams", positive(settings.max_streams))
            store.putString("$prefix.max_connections", positive(settings.max_connections))
            store.putString("$prefix.min_streams", maxOf(0, settings.min_streams).toString())
            store.putBoolean("$prefix.padding", settings.padding)
            store.putBoolean("$prefix.brutal.enabled", settings.brutal)
            store.putString("$prefix.brutal.up_mbps", positive(settings.brutal_up_mbps))
            store.putString("$prefix.brutal.down_mbps", positive(settings.brutal_down_mbps))
        }

        override fun read() = MuxSettings(
            protocol = store.getString("$prefix.protocol").orEmpty(),
            by_connections = store.getString("$prefix.mode") == MODE_CONNECTIONS,
            max_streams = number("max_streams"),
            max_connections = number("max_connections"),
            min_streams = number("min_streams"),
            padding = store.getBoolean("$prefix.padding", false),
            brutal = store.getBoolean("$prefix.brutal.enabled", false),
            brutal_up_mbps = number("brutal.up_mbps"),
            brutal_down_mbps = number("brutal.down_mbps"),
        )
    }
}

/** The QUIC tuning block (`quic.*`) of hysteria, tuic and masque. */
object QuicBlock {
    fun bind(pbm: PreferenceBindingManager, prefix: String = "quic") {
        pbm.text("$prefix.idle_timeout")
        pbm.text("$prefix.keep_alive_period")
        pbm.text("$prefix.stream_receive_window")
        pbm.text("$prefix.connection_receive_window")
        pbm.int("$prefix.max_concurrent_streams")
        pbm.int("$prefix.initial_packet_size")
        pbm.tri("$prefix.disable_path_mtu_discovery", "$prefix.disable_path_mtu_discovery_unspecified")
    }
}

/** The sing-box V2Ray transport block (`transport.*`) of vmess, vless and trojan. */
object TransportBlock {
    fun bind(pbm: PreferenceBindingManager, prefix: String = "transport") {
        pbm.text("$prefix.type")
        pbm.text("$prefix.host")
        pbm.text("$prefix.path")
        pbm.text("$prefix.method")
        pbm.text("$prefix.headers")
        pbm.text("$prefix.idle_timeout")
        pbm.text("$prefix.ping_timeout")
        pbm.int("$prefix.max_early_data")
        pbm.text("$prefix.early_data_header_name")
        pbm.text("$prefix.service_name")
    }
}

/** The dial fields every outbound carries (`dial.*`), less the bind fields, which DialFields.build never emits. */
object DialBlock {
    fun bind(pbm: PreferenceBindingManager, prefix: String = "dial") {
        pbm.text("$prefix.connect_timeout")
        pbm.bool("$prefix.tcp_fast_open")
        pbm.bool("$prefix.tcp_multi_path")
        pbm.bool("$prefix.udp_fragment")
        bindQuicOpener(pbm, prefix)
        pbm.bool("$prefix.reuse_addr")
    }

    /** The one dial field the QUIC protocols' editors show. */
    fun bindQuicOpener(pbm: PreferenceBindingManager, prefix: String = "dial") {
        pbm.bool("$prefix.quic_opener")
    }
}

/**
 * The header rows' text (headers_hint): a name line then a value line per header, so a "Name: value" line shifts every
 * pair after it. "|" separates headers in share links.
 */
fun headerLines(text: String): String {
    val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.any { it.contains('|') }) return vtr(R.string.validation_header_pipe)
    if (lines.size % 2 != 0) return vtr(R.string.validation_header_lines)
    for (i in lines.indices step 2) {
        val message = Validation.httpToken(lines[i])
        if (message.isNotEmpty()) return vtr(R.string.validation_naive_header_name, lines[i], message)
    }
    return ""
}
