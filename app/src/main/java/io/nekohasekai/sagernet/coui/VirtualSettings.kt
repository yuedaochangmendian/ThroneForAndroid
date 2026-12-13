package io.nekohasekai.sagernet.coui

import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.group.SubscriptionScheduler
import io.nekohasekai.sagernet.group.RemoteRouteUpdater
import kotlin.math.abs

/**
 * The `persistent="false"` rows of the settings XMLs: they have no setting of their own, the View screens translated
 * them into another field. Without this table the COUI rows would write keys nothing reads (the switch would look
 * right and change nothing), so each one is bound to the same field and side effect the View screen used.
 *
 * Sign-encoded settings (auto-update minutes, the two API ports) keep their magnitude while off: negative is off.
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

    fun bool(key: String): Boolean = when (key) {
        "inboundAllowLan" -> DataStore.allowLanAccess
        "tunBypassPrivateRanges" -> !DataStore.disablePrivateRangeBypass
        "routeAutoUpdateEnabled" -> DataStore.routeAutoUpdate > 0
        "subAutoUpdateEnabled" -> DataStore.subAutoUpdate > 0
        "coreClashApiEnabled" -> DataStore.clashApiEnabled
        "coreApiDashboardEnabled" -> DataStore.coreBoxApiPort > 0
        else -> false
    }

    fun setBool(key: String, value: Boolean) {
        when (key) {
            "inboundAllowLan" ->
                DataStore.inboundAddress =
                    if (value) SettingsRegistry.LAN_ADDRESS else SettingsRegistry.LOOPBACK_ADDRESS
            "tunBypassPrivateRanges" -> DataStore.disablePrivateRangeBypass = !value
            "routeAutoUpdateEnabled" -> {
                DataStore.routeAutoUpdate = if (value) routeMinutes() else -routeMinutes()
                RemoteRouteUpdater.schedule()
            }
            "subAutoUpdateEnabled" -> {
                DataStore.subAutoUpdate = if (value) subMinutes() else -subMinutes()
                SubscriptionScheduler.schedule()
            }
            "coreClashApiEnabled" -> DataStore.coreBoxClashApi = if (value) clashPort() else -clashPort()
            "coreApiDashboardEnabled" -> DataStore.coreBoxApiPort = if (value) apiPort() else -apiPort()
        }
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
            "routeAutoUpdateInterval", "subAutoUpdateInterval" ->
                n in SettingChecksMin.MINUTES..SettingChecksMin.MAX_MINUTES
            "coreClashApiPort", "coreApiDashboardPort" -> n in 1..65535
            else -> false
        }
    }

    /** False when the value is not acceptable; the row keeps its old value, as the View gate did. */
    fun setText(key: String, value: String): Boolean {
        if (!accepts(key, value)) return false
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
            "coreClashApiPort" -> DataStore.coreBoxClashApi = if (bool("coreClashApiEnabled")) n else -n
            "coreApiDashboardPort" -> DataStore.coreBoxApiPort = if (bool("coreApiDashboardEnabled")) n else -n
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
        abs(DataStore.coreBoxApiPort).takeIf { it > 0 } ?: SettingsRegistry.CORE_BOX_API_PORT.default
}

/** The auto-update bounds of SettingChecks, repeated here so the registry does not depend on the View screens. */
private object SettingChecksMin {
    const val MINUTES = 30
    const val MAX_MINUTES = 525600
}
