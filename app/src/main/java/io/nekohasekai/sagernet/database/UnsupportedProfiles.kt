package io.nekohasekai.sagernet.database

import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.outbound.json.JsonInput

/**
 * Profiles whose types the MiChongs core no longer supports (michongs-core-migration 2.6 + 3.8): the xray family
 * (`xrayvless`, `custom` with an Xray outbound / Xray full-config sub-type) and the retired protocols (`mieru`,
 * `trusttunnel`, `dnstt`, `masterdns`, `openvpn`, `openconnect`, `autoselector`). The types are matched as string
 * literals so this object does not depend on the outbound type classes being present.
 */
object UnsupportedProfiles {

    private val RETIRED_TYPES = setOf(
        "xrayvless",
        "mieru", "trusttunnel", "dnstt", "masterdns", "openvpn", "openconnect", "autoselector",
    )

    private val RETIRED_CUSTOM_SUBTYPES = setOf("xrayoutbound", "xrayfullconfig")

    /** The 10 xray settings keys removed from the registry; their stored rows are cleared with the xray profiles. */
    val XRAY_SETTING_KEYS = listOf(
        "xray_mux_concurrency",
        "xray_mux_max_connections",
        "xray_mux_xudp_concurrency",
        "xray_mux_xudp_proxy_udp443",
        "xray_mux_default_on",
        "xray_log_level",
        "xray_vless_preference",
        "xray_geoip_url",
        "xray_geosite_url",
        "xray_use_system_ca",
    )

    /** Whether a stored `(type, outbound_json)` pair is one of the retired types. */
    @JvmStatic
    fun isUnsupported(type: String, outboundJson: String?): Boolean {
        if (type in RETIRED_TYPES) return true
        if (type != "custom") return false
        val subtype = runCatching {
            JsonInput.parseObjectOrNull(outboundJson.orEmpty())?.string("subtype")
        }.getOrNull()
        return subtype in RETIRED_CUSTOM_SUBTYPES
    }

    @JvmStatic
    fun isUnsupported(profile: ProxyEntity): Boolean = isUnsupported(profile.type, profile.outboundJson)

    fun isMarkedDone(): Boolean = SagerDatabase.markerDao.get(MarkerEntity.UNSUPPORTED_PROFILES_REMOVED) != null

    /** Stored profiles of the final retired set in id order; empty once the one-time cleanup marker is set. */
    fun findPending(): List<ProxyEntity> {
        if (isMarkedDone()) return emptyList()
        return SagerDatabase.proxyDao.getAll().filter(::isUnsupported).sortedBy { it.id }
    }

    fun markDone() {
        SagerDatabase.markerDao.put(
            MarkerEntity(MarkerEntity.UNSUPPORTED_PROFILES_REMOVED, System.currentTimeMillis() / 1000)
        )
    }

    /**
     * Deletes [ids] (stopping the service when one of them is running) and, only when every row was removed, clears
     * the retired xray setting rows and sets the one-time marker. Returns the delete outcome so the caller can retry
     * when the database write failed.
     */
    suspend fun deleteProfiles(ids: List<Long>): ProfileManager.DeleteOutcome {
        val outcome = ProfileManager.batchDeleteProfiles(ids.distinct(), stopRunning = true)
        if (outcome.ok) {
            clearXraySettings()
            markDone()
        } else {
            Logs.w("Unsupported profile cleanup failed: kept=${outcome.kept}")
        }
        return outcome
    }

    /** Removes the retired xray settings rows; unknown keys are otherwise ignored by the settings registry. */
    fun clearXraySettings() {
        val store = DataStore.configurationStore
        for (key in XRAY_SETTING_KEYS) if (store.contains(key)) store.remove(key)
    }
}
