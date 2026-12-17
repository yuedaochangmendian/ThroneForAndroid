package io.nekohasekai.sagernet.coui.state

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.group.RemoteRouteUpdater
import io.nekohasekai.sagernet.group.SubscriptionScheduler
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ui.settings.SettingChecks
import kotlin.math.abs

/**
 * The `persistent="false"` rows of the settings XMLs: they have no setting of their own, the View screens translated
 * them into another field. Without this table the COUI rows would write keys nothing reads (the switch would look
 * right and change nothing), so each one is bound to the same field and side effect the View screen used.
 *
 * Sign-encoded settings (auto-update minutes, the two API ports) keep their magnitude while off: negative is off.
 * Validation and listener-conflict checks run before any write; accepted changes reload a running service where
 * the View screens called needReload().
 */
object VirtualSettings {

    /** True when [key] is a virtual row rather than a stored setting. */
    fun handles(key: String?): Boolean = key != null && key in KEYS

    private val KEYS = setOf(
        "inboundAllowLan", "tunBypassPrivateRanges",
        "routeAutoUpdateEnabled", "routeAutoUpdateInterval",
        "subAutoUpdateEnabled", "subAutoUpdateInterval",
        "coreClashApiEnabled", "coreClashApiPort",
        "coreApiDashboardEnabled", "coreApiDashboardPort",
    )

    private val NUMERIC_KEYS = setOf(
        "routeAutoUpdateInterval", "subAutoUpdateInterval", "coreClashApiPort", "coreApiDashboardPort",
    )

    private const val MINUTES = 30
    private const val MAX_MINUTES = 525600

    fun isNumeric(key: String?): Boolean = key != null && key in NUMERIC_KEYS

    fun bool(key: String): Boolean = when (key) {
        "inboundAllowLan" -> DataStore.allowLanAccess
        "tunBypassPrivateRanges" -> !DataStore.disablePrivateRangeBypass
        "routeAutoUpdateEnabled" -> DataStore.routeAutoUpdate > 0
        "subAutoUpdateEnabled" -> DataStore.subAutoUpdate > 0
        "coreClashApiEnabled" -> DataStore.clashApiEnabled
        "coreApiDashboardEnabled" -> DataStore.coreBoxApiPort > 0
        else -> false
    }

    /** Refuses a change that would give two local listeners one port; null when acceptable. */
    fun validateBool(key: String, value: Boolean): String? {
        val pending: Map<String, String>? = when (key) {
            "coreClashApiEnabled" ->
                if (value) mapOf(SettingsRegistry.CORE_BOX_CLASH_API.key to clashPort().toString()) else null
            "coreApiDashboardEnabled" ->
                if (value) mapOf(SettingsRegistry.CORE_BOX_API_PORT.key to apiPort().toString()) else null
            else -> null
        }
        if (pending != null && SettingsRegistry.portConflict(pending) != null) {
            return SettingChecks.portConflict(pending)
        }
        return null
    }

    /** Returns null on success or the reason the write was refused (no write happens then). */
    fun setBool(key: String, value: Boolean): String? {
        validateBool(key, value)?.let { return it }
        when (key) {
            "inboundAllowLan" -> {
                DataStore.inboundAddress =
                    if (value) SettingsRegistry.LAN_ADDRESS else SettingsRegistry.LOOPBACK_ADDRESS
                SettingsBehavior.reloadIfRunning()
            }

            "tunBypassPrivateRanges" -> {
                DataStore.disablePrivateRangeBypass = !value
                SettingsBehavior.reloadIfRunning()
            }

            "routeAutoUpdateEnabled" -> {
                DataStore.routeAutoUpdate = if (value) routeMinutes() else -routeMinutes()
                RemoteRouteUpdater.schedule()
            }

            "subAutoUpdateEnabled" -> {
                DataStore.subAutoUpdate = if (value) subMinutes() else -subMinutes()
                SubscriptionScheduler.schedule()
            }

            "coreClashApiEnabled" -> {
                DataStore.coreBoxClashApi = if (value) clashPort() else -clashPort()
                SettingsBehavior.reloadIfRunning()
            }

            "coreApiDashboardEnabled" -> {
                DataStore.coreBoxApiPort = if (value) apiPort() else -apiPort()
                SettingsBehavior.reloadIfRunning()
            }
        }
        return null
    }

    fun text(key: String): String = when (key) {
        "routeAutoUpdateInterval" -> routeMinutes().toString()
        "subAutoUpdateInterval" -> subMinutes().toString()
        "coreClashApiPort" -> clashPort().toString()
        "coreApiDashboardPort" -> apiPort().toString()
        else -> ""
    }

    /** False when the value is not acceptable; the row keeps its old value, as the View gate did. */
    fun accepts(key: String, value: String): Boolean {
        val n = value.trim().toIntOrNull() ?: return false
        return when (key) {
            "routeAutoUpdateInterval", "subAutoUpdateInterval" -> n in MINUTES..MAX_MINUTES
            "coreClashApiPort", "coreApiDashboardPort" -> n in 1..65535
            else -> false
        }
    }

    /** Null when the value is acceptable, else the dialog error message. */
    fun validate(key: String, raw: String): String? {
        val text = raw.trim()
        val n = text.toIntOrNull()
        return when (key) {
            "routeAutoUpdateInterval", "subAutoUpdateInterval" ->
                if (n == null || n !in MINUTES..MAX_MINUTES) app.getString(R.string.invalid_number, text) else null

            "coreClashApiPort", "coreApiDashboardPort" -> {
                if (n == null || n !in 1..65535) return app.getString(R.string.invalid_port, text)
                val realKey = if (key == "coreClashApiPort") SettingsRegistry.CORE_BOX_CLASH_API.key
                else SettingsRegistry.CORE_BOX_API_PORT.key
                val enabled = bool(if (key == "coreClashApiPort") "coreClashApiEnabled" else "coreApiDashboardEnabled")
                if (enabled) {
                    val pending = mapOf(realKey to text)
                    if (SettingsRegistry.portConflict(pending) != null) return SettingChecks.portConflict(pending)
                }
                null
            }

            else -> if (accepts(key, text)) null else app.getString(R.string.invalid_number, text)
        }
    }

    /** False when the value is not acceptable; the row keeps its old value, as the View gate did. */
    fun setText(key: String, value: String): Boolean {
        if (validate(key, value) != null || !accepts(key, value)) return false
        val n = value.trim().toInt()
        when (key) {
            "routeAutoUpdateInterval" -> {
                DataStore.routeAutoUpdate = if (bool("routeAutoUpdateEnabled")) n else -n
                RemoteRouteUpdater.schedule()
            }

            "subAutoUpdateInterval" -> {
                DataStore.subAutoUpdate = if (bool("subAutoUpdateEnabled")) n else -n
                SubscriptionScheduler.schedule()
            }

            "coreClashApiPort" -> {
                DataStore.coreBoxClashApi = if (bool("coreClashApiEnabled")) n else -n
                SettingsBehavior.reloadIfRunning()
            }

            "coreApiDashboardPort" -> {
                DataStore.coreBoxApiPort = if (bool("coreApiDashboardEnabled")) n else -n
                SettingsBehavior.reloadIfRunning()
            }

            else -> return false
        }
        return true
    }

    /** A virtual text row is editable only while its switch is on (the View screens disabled it). */
    fun enabled(key: String): Boolean = when (key) {
        "routeAutoUpdateInterval" -> bool("routeAutoUpdateEnabled")
        "subAutoUpdateInterval" -> bool("subAutoUpdateEnabled")
        "coreClashApiPort" -> bool("coreClashApiEnabled")
        "coreApiDashboardPort" -> bool("coreApiDashboardEnabled")
        else -> true
    }

    private fun routeMinutes() =
        abs(DataStore.routeAutoUpdate).takeIf { it > 0 } ?: -SettingsRegistry.ROUTE_AUTO_UPDATE.default

    private fun subMinutes() =
        abs(DataStore.subAutoUpdate).takeIf { it > 0 } ?: -SettingsRegistry.SUB_AUTO_UPDATE.default

    private fun clashPort() =
        abs(DataStore.coreBoxClashApi).takeIf { it > 0 } ?: -SettingsRegistry.CORE_BOX_CLASH_API.default

    private fun apiPort() =
        abs(DataStore.coreBoxApiPort).takeIf { it > 0 }
            ?: DataStore.userPortDefault(SettingsRegistry.CORE_BOX_API_PORT)
}
