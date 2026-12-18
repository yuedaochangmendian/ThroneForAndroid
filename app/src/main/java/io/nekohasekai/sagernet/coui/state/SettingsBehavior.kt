package io.nekohasekai.sagernet.coui.state

import io.nekohasekai.sagernet.BootReceiver
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.SpeedTestSettings
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingValidators
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.group.SubscriptionScheduler
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.outbound.common.QuicChecks
import io.nekohasekai.sagernet.outbound.config.DnsServers
import io.nekohasekai.sagernet.outbound.config.ExitThrough
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.ui.settings.SettingChecks
import io.nekohasekai.sagernet.update.UpdateScheduler
import io.nekohasekai.sagernet.validation.Empty
import io.nekohasekai.sagernet.validation.Validation
import io.nekohasekai.sagernet.widget.ExitIp

/**
 * The COUI XML settings' validation and post-write side effects: the same rules and reload/restart
 * triggers the View settings fragments bound, without the View fragments. Validation returns null
 * when the value is acceptable; a refused value stays in the dialog with the returned message.
 */
object SettingsBehavior {

    private val PASSWORD_KEYS = setOf(
        "inbound_pass",
        "core_box_clash_api_secret",
        "core_box_api_secret",
        "warp_private_key",
        "warp_masque_private_key",
        Key.WEBDAV_PASSWORD,
    )

    /** Snake-case desktop keys and camel-case Android keys both count (e.g. webdavPassword, coreBoxApiSecret). */
    private val PASSWORD_SUFFIXES = listOf(
        "_secret", "_password", "_private_key",
        "Secret", "Password", "PrivateKey",
    )

    /** Integer rows the View screens accepted blank and stored as 0. */
    private val BLANK_AS_ZERO_KEYS = setOf(
        "mux_min_streams",
        "h2_max_concurrent_streams",
        "quic_initial_packet_size",
        "ntp_server_port",
    )

    private val WARP_RELOAD_KEYS = setOf(
        "warp_mode", "warp_ep", "warp_private_key", "warp_public_key", "warp_ifc_addrs", "warp_reserved",
        "warp_masque_ep", "warp_masque_private_key", "warp_masque_peer_public_key", "warp_masque_ifc_addrs",
        "warp_masque_sni", "warp_masque_http_mode",
    )

    private val NO_RELOAD_KEYS = setOf(
        // Android-only UI / appearance preferences
        "remember_enable", "kill_switch", "hideFromRecentApps", "allow_beta_update", "updateCheckAuto",
        "skip_delete_confirmation", "show_config_security", "alwaysShowAddress", "compactProfileRows",
        "compactGroupCards", "appLanguage", "appTheme", "useSystemTheme", "nightTheme", "amoledTheme",
        "notificationActions", "showDirectSpeed", "showGroupInNotification", "notificationPermission",
        CouiAppearance.KEY_BLUR, CouiAppearance.KEY_DARK_STYLE, "backup_parts",
        // testing / app-request / subscription-client preferences (not in the core config)
        "test_url", "direct_test_url", "exit_country_lookup", "exit_lookup_provider", "service_check_services",
        "user_agent2", "net_use_proxy", "net_insecure", "appTLSVersion",
        "sub_auto_update", "sub_auto_update_last", "sub_clear", "sub_show_change_popup", "sub_send_hwid",
        "sub_custom_hwid_params", "sub_respect_server_interval", "sub_tls_version", "sub_http_version",
        "deviceName",
    )

    fun isPassword(key: String?): Boolean {
        if (key == null) return false
        return key in PASSWORD_KEYS || PASSWORD_SUFFIXES.any { key.endsWith(it) }
    }

    /** True for stored integer settings and the sign-encoded virtual port/interval keys. */
    fun isNumeric(key: String?): Boolean {
        if (key == null) return false
        if (VirtualSettings.handles(key)) return VirtualSettings.isNumeric(key)
        return when (SettingsRegistry.find(key)) {
            is SettingsRegistry.IntSetting, is SettingsRegistry.LongSetting -> true
            else -> false
        }
    }

    fun passwordSummary(value: String): String =
        if (value.isEmpty()) "" else "•".repeat(value.length.coerceAtMost(16))

    /** Validates one row's new text; null when acceptable, else the message to show in the dialog. */
    fun validate(row: SettingRow, raw: String): String? = validateKey(row.key, raw, row)

    fun validateKey(key: String?, raw: String, row: SettingRow? = null): String? {
        if (key == null) return null
        val text = if (isPassword(key)) raw else raw.trim()
        if (VirtualSettings.handles(key)) return VirtualSettings.validate(key, text)
        if (text.isEmpty() && key in BLANK_AS_ZERO_KEYS && key != "quic_initial_packet_size") return null
        when (key) {
            Key.SERVICE_MODE -> {
                val pending = mapOf(Key.SERVICE_MODE to text)
                if (SettingsRegistry.portConflict(pending) != null) return SettingChecks.portConflict(pending)
                return null
            }

            "inbound_socks_port", "core_dns_in_port" -> {
                val setting = SettingsRegistry.find(key)
                if (setting != null && !setting.accepts(text)) return app.getString(R.string.invalid_port, text)
                val pending = mapOf(key to text)
                if (SettingsRegistry.portConflict(pending) != null) return SettingChecks.portConflict(pending)
                return null
            }

            "remote_dns", "direct_dns" -> {
                if (text.isEmpty()) return app.getString(R.string.invalid_dns_address, text)
                return DnsServers.dnsAddressListProblem(text).ifEmpty { null }
            }

            "core_box_underlying_dns" -> {
                if (text.isEmpty()) return null
                val parsed = DnsServers.parseDnsAddress(text)
                val address = parsed.address ?: return parsed.why
                if (address.type == "local" || address.type == "dhcp" || Validation.ip(address.server).isEmpty()) return null
                return app.getString(R.string.validation_dns_local_ip)
            }

            "quic_initial_packet_size" -> {
                if (text.isEmpty()) return null
                return QuicChecks.quicInitialPacketSize(text).ifEmpty { null }
            }

            // 0 is the default and stays valid while TCP Brutal is off; while it is on both speeds must be set.
            "mux_brutal_up_mbps", "mux_brutal_down_mbps" -> {
                val n = text.toIntOrNull()
                if (n == null || n < 0 || (DataStore.muxBrutal && n < 1)) {
                    return app.getString(R.string.invalid_number, text)
                }
                return null
            }

            "ntp_server_port" -> {
                if (text.isEmpty()) return null
                if (!SettingsRegistry.NTP_SERVER_PORT.accepts(text)) return app.getString(R.string.invalid_port, text)
                return null
            }

            "core_box_clash_listen_addr" ->
                return Validation.host(text, Empty.Allowed).ifEmpty { null }

            "ntp_server_address" ->
                return Validation.host(text, Empty.Allowed).ifEmpty { null }

            "vpn_private_ranges" -> {
                for (line in SettingValidators.lines(text)) {
                    if (!SettingValidators.isPrivateRange(line)) {
                        return app.getString(R.string.invalid_value, line)
                    }
                }
                return null
            }

            "vpn_tun_ipv4_cidr" ->
                return if (!SettingValidators.isCidr(text, ipv6 = false)) {
                    app.getString(R.string.invalid_cidr, text)
                } else null

            "vpn_tun_ipv6_cidr" ->
                return if (!SettingValidators.isCidr(text, ipv6 = true)) {
                    app.getString(R.string.invalid_cidr, text)
                } else null

            "fragment_size", "fragment_sleep" ->
                return if (!SettingValidators.isRangeOrEmpty(text)) {
                    app.getString(R.string.invalid_fragment_range, text)
                } else null

            "dns_query_timeout", "dns_optimistic_timeout", "ntp_interval",
            "h2_idle_timeout", "h2_keep_alive_period" ->
                return if (!SettingValidators.isDurationOrEmpty(text)) {
                    app.getString(R.string.invalid_duration, text)
                } else null

            "h2_stream_receive_window", "h2_connection_receive_window" ->
                return Validation.memoryBytes(text, allowBareInteger = true).ifEmpty { null }

            "test_url" ->
                return Validation.url(text, listOf("http", "https"), Empty.Required).ifEmpty { null }

            "direct_test_url" ->
                return if (text.isEmpty() || SpeedTestSettings.isValidHttpUrl(text)) null
                else app.getString(R.string.invalid_value, text)

            "user_agent2" -> return SettingChecks.headerValue(text).ifEmpty { null }

            "sub_custom_hwid_params" -> return SettingChecks.hwidParams(text).ifEmpty { null }

            "custom_inbound", "dns_object" -> {
                val problem = validateJsonObject(
                    text,
                    allowEmpty = row?.jsonAllowEmpty ?: false,
                    requireObject = row?.jsonRequireObject ?: true,
                )
                if (problem != null) return problem
                if (text.isEmpty()) return null
                val root = JsonInput.parseObjectOrNull(text) ?: return null
                return if (key == "custom_inbound") validateCustomInbound(root) else validateDnsObject(root)
            }

            "dns_predefined_rules" -> {
                val lines = SettingValidators.lines(text)
                val bad = lines.firstOrNull { !SettingValidators.isPredefinedDns(listOf(it)) }
                return if (bad != null) app.getString(R.string.invalid_predefined_dns, bad) else null
            }
        }

        val setting = SettingsRegistry.find(key) ?: return null
        if (setting is SettingsRegistry.IntSetting) {
            if (!setting.accepts(text)) {
                return if ("port" in key) app.getString(R.string.invalid_port, text)
                else app.getString(R.string.invalid_number, text)
            }
        }
        if (setting is SettingsRegistry.LongSetting) {
            if (!setting.accepts(text)) {
                return if ("port" in key) app.getString(R.string.invalid_port, text)
                else app.getString(R.string.invalid_number, text)
            }
        }
        if (setting is SettingsRegistry.StringSetting && !setting.accepts(text)) {
            return app.getString(R.string.invalid_value, text)
        }
        return null
    }

    private fun validateJsonObject(text: String, allowEmpty: Boolean, requireObject: Boolean): String? {
        if (text.isEmpty()) return if (allowEmpty) null else app.getString(R.string.validation_required)
        val parsed = JsonInput.parse(text)
        if (parsed.error != 0) {
            val (line, column) = JsonInput.lineColumn(text, parsed.offset).let { it[0] to it[1] }
            return app.getString(
                R.string.validation_json,
                JsonInput.errorString(parsed.error),
                line.toString(),
                column.toString(),
            )
        }
        val value = parsed.value
        if (requireObject && value !is io.nekohasekai.sagernet.outbound.json.JsonObject) {
            return app.getString(R.string.validation_json_object)
        }
        if (value !is io.nekohasekai.sagernet.outbound.json.JsonObject &&
            value !is io.nekohasekai.sagernet.outbound.json.JsonArray
        ) {
            return app.getString(R.string.raw_json_invalid)
        }
        return null
    }

    private fun itemIssue(field: String, message: String): String =
        app.getString(R.string.validation_item, field, message)

    /**
     * custom_inbound's structure (ConfigGenerator.appendCustomInbounds): `inbounds` is a list whose entries are
     * objects with a type, unique non-empty tags and a listen_port in 0..65535, and no repeated listen endpoints.
     */
    private fun validateCustomInbound(root: JsonObject): String? {
        val raw = root["inbounds"] ?: return null
        val inbounds = raw as? JsonArray
            ?: return itemIssue("custom_inbound.inbounds", app.getString(R.string.validation_json_list_type))
        val usedTags = HashSet<String>()
        val usedEndpoints = HashSet<String>()
        for ((i, entry) in inbounds.withIndex()) {
            val item = entry as? JsonObject
                ?: return itemIssue("custom_inbound.inbounds[$i]", app.getString(R.string.validation_json_object))
            val type = (item["type"] as? String)?.trim().orEmpty()
            if (type.isEmpty()) {
                return itemIssue("custom_inbound.inbounds[$i].type", app.getString(R.string.validation_required))
            }
            val tag = item.string("tag").trim()
            if (tag.isNotEmpty() && !usedTags.add(tag)) {
                return itemIssue("custom_inbound.inbounds[$i].tag", app.getString(R.string.invalid_value, tag))
            }
            if (item.contains("listen_port")) {
                val validNumber = item.isNumber("listen_port")
                val port = if (validNumber) item.int("listen_port") else -1
                if (!validNumber || port !in 0..65535) {
                    return itemIssue(
                        "custom_inbound.inbounds[$i].listen_port",
                        app.getString(R.string.invalid_port, item.variantString("listen_port")),
                    )
                }
                if (port > 0) {
                    val listen = item.string("listen").trim().ifEmpty { "::" }
                    if (!usedEndpoints.add("$listen:$port")) {
                        return itemIssue(
                            "custom_inbound.inbounds[$i].listen_port",
                            app.getString(R.string.validation_port_used, port.toString(), listen),
                        )
                    }
                }
            }
        }
        return null
    }

    /**
     * dns_object's structure (matches DnsServers.parseCustomDnsObject): `servers` is required and is a list of
     * objects with a type, a required unique tag, an address for address-based transports and a whole
     * server_port in 0..65535; `rules` is a list when present.
     */
    private fun validateDnsObject(root: JsonObject): String? {
        if (root.contains("rules") && root["rules"] !is JsonArray) {
            return itemIssue("dns_object.rules", app.getString(R.string.validation_json_list_type))
        }
        val servers = root["servers"] as? JsonArray
            ?: return itemIssue("dns_object.servers", app.getString(R.string.validation_json_list_type))
        val usedTags = HashSet<String>()
        for ((i, entry) in servers.withIndex()) {
            val server = entry as? JsonObject
                ?: return itemIssue("dns_object.servers[$i]", app.getString(R.string.validation_json_object))
            val type = (server["type"] as? String)?.trim().orEmpty()
            if (type.isEmpty()) {
                return itemIssue("dns_object.servers[$i].type", app.getString(R.string.validation_required))
            }
            val tag = server.string("tag").trim()
            if (tag.isEmpty()) {
                return itemIssue("dns_object.servers[$i].tag", app.getString(R.string.validation_required))
            }
            if (!usedTags.add(tag)) {
                return itemIssue("dns_object.servers[$i].tag", app.getString(R.string.invalid_value, tag))
            }
            if (type in DNS_ADDRESS_SERVER_TYPES && server.string("server").trim().isEmpty()) {
                return itemIssue("dns_object.servers[$i].server", app.getString(R.string.validation_required))
            }
            if (server.contains("server_port")) {
                val validNumber = server.isNumber("server_port")
                val port = if (validNumber) server.int("server_port") else -1
                if (!validNumber || port !in 0..65535) {
                    return itemIssue(
                        "dns_object.servers[$i].server_port",
                        app.getString(R.string.invalid_port, server.variantString("server_port")),
                    )
                }
            }
        }
        return null
    }

    private val DNS_ADDRESS_SERVER_TYPES = setOf("udp", "tcp", "tls", "quic", "https", "h3")

    /** Refuses a switch change that would give two local listeners one port or enable invalid multiplex settings. */
    fun validateBool(key: String?, value: Boolean): String? {
        if (key == null) return null
        if (VirtualSettings.handles(key)) return VirtualSettings.validateBool(key, value)
        if (key == SettingsRegistry.MUX_BRUTAL.key && value &&
            (DataStore.muxBrutalUpMbps <= 0 || DataStore.muxBrutalDownMbps <= 0)
        ) {
            return app.getString(R.string.validation_mux_brutal_both_speeds)
        }
        val pending: Map<String, String>? = when (key) {
            // Turning mixed inbound off (the switch's false) brings its fixed port back.
            SettingsRegistry.DISABLE_MIXED_INBOUND.key ->
                if (!value) mapOf(SettingsRegistry.DISABLE_MIXED_INBOUND.key to "false") else null
            SettingsRegistry.RANDOM_INBOUND_PORT.key ->
                if (!value) mapOf(SettingsRegistry.RANDOM_INBOUND_PORT.key to "false") else null
            else -> null
        }
        if (pending != null && SettingsRegistry.portConflict(pending) != null) {
            return SettingChecks.portConflict(pending)
        }
        return null
    }

    /** Turns a blank numeric row into the 0 the View screens stored, so the registry accepts it. */
    fun normalize(key: String?, value: String): String {
        if (key == null) return value
        val text = if (isPassword(key)) value else value.trim()
        return if (key in BLANK_AS_ZERO_KEYS && text.isEmpty()) "0" else value
    }

    fun reloadIfRunning() {
        if (DataStore.serviceState.started) SagerNet.reloadService()
    }

    /** Side effects of a stored boolean change (after the value was written). */
    fun afterBoolWrite(key: String, value: Boolean) {
        when (key) {
            "remember_enable" -> BootReceiver.enabled = value
            "kill_switch" -> {
                if (!value) SagerNet.killSwitchOff()
                if (DataStore.enableTunRouting) reloadIfRunning()
            }
            "hideFromRecentApps" -> BackupCoordinator.applyHideFromRecentApps(app, value)
            "updateCheckAuto" -> UpdateScheduler.schedule(enabled = value)
            "exit_country_lookup" -> if (!value) ExitIp.clear()
            "notificationActions", "showDirectSpeed", "showGroupInNotification" ->
                if (DataStore.serviceState.started) SagerNet.refreshNotification()

            "sub_respect_server_interval" -> SubscriptionScheduler.schedule()
        }
        if (key == "remember_enable" || key == "hideFromRecentApps" || key == "updateCheckAuto" ||
            key == "notificationActions" || key == "showDirectSpeed" || key == "showGroupInNotification" ||
            key == "sub_respect_server_interval"
        ) return
        if (key in WARP_RELOAD_KEYS) {
            if (DataStore.isWarpExit) reloadIfRunning()
            return
        }
        if (key in NO_RELOAD_KEYS) return
        reloadIfRunning()
    }

    /** Side effects of a stored string change (after the value was written). */
    fun afterRawWrite(key: String, value: String) {
        when (key) {
            Key.SERVICE_MODE -> {
                if (DataStore.serviceState.started) SagerNet.stopService()
                return
            }
            "exit_through" -> {
                reloadIfRunning()
                return
            }
            "updateCheckAuto", "remember_enable", "hideFromRecentApps" -> return
        }
        if (key in WARP_RELOAD_KEYS) {
            if (DataStore.isWarpExit) reloadIfRunning()
            return
        }
        if (key in NO_RELOAD_KEYS) return
        reloadIfRunning()
    }

    /** Side effects after a string-set (multi-select) change. */
    fun afterStringSetWrite(key: String) {
        if (key == "notificationActions" && DataStore.serviceState.started) SagerNet.refreshNotification()
    }

    /** The exit entries/values injected for the dynamic `exit_through` menu. */
    fun exitEntries(context: android.content.Context): Pair<List<String>, List<String>> {
        val labels = ExitThrough.entries.map { exit ->
            when (exit) {
                ExitThrough.SERVER -> context.getString(R.string.exit_server)
                ExitThrough.WARP -> exit.displayName
            }
        }
        return labels to ExitThrough.entries.map { it.value }
    }
}
