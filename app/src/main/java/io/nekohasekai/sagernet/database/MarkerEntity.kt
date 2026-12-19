package io.nekohasekai.sagernet.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** The desktop's `markers(key, marked_at)` table (MarkersRepo.cpp:8-15): one-time flags, stored opaque. */
@Entity(tableName = MarkerEntity.TABLE)
data class MarkerEntity(
    @PrimaryKey var key: String = "",
    /** Epoch seconds. */
    @ColumnInfo(name = "marked_at", defaultValue = "(strftime('%s','now'))") var markedAt: Long = 0L,
) {

    companion object {
        const val TABLE = "markers"

        /** Set once the IPv6 private ranges are in vpn_private_ranges (DatabaseManager.cpp:130-146). */
        const val TUN_PRIVATE_RANGES_IPV6 = "migration.tun_private_ranges_ipv6"

        /** Set once simple_dl_url's old 1mb default has moved to 5mb (DatabaseManager.cpp applyMigrations). */
        const val SIMPLE_DL_URL_5MB = "migration.simple_dl_url_5mb"

        /** Set once the old 5000 url_test_timeout_ms default has risen to the registry's current default. */
        const val URL_TEST_TIMEOUT_5S = "migration.url_test_timeout_5s"

        /** Set once the stock test defaults (http gstatic / 5-8s / 10 probes) moved to the current ones. */
        const val TEST_DEFAULTS_2026_12 = "migration.test_defaults_2026_12"

        /**
         * Set once an install that enabled Apps VPN mode without ever touching the bypass switch has been given
         * bypass_mode's old default explicitly ([DataStore.migrateSettings]).
         */
        const val BYPASS_MODE_LEGACY_DEFAULT = "migration.bypass_mode_legacy_default"

        /**
         * Set once the upgrade cleanup of profiles the MiChongs core no longer supports has finished (final type set
         * of tasks 2.6 + 3.8: xrayvless, custom Xray outbound/full config, mieru, trusttunnel, dnstt, masterdns,
         * openvpn, openconnect, autoselector). A later type-set extension must use a new key so it is scanned again.
         */
        const val UNSUPPORTED_PROFILES_REMOVED = "migration.unsupported_profiles_removed"
    }

    @androidx.room.Dao
    interface Dao {

        @Query("SELECT * FROM `markers` ORDER BY `key`")
        fun all(): List<MarkerEntity>

        @Query("SELECT * FROM `markers` WHERE `key` = :key")
        fun get(key: String): MarkerEntity?

        @Insert(onConflict = OnConflictStrategy.REPLACE)
        fun put(marker: MarkerEntity)

        @Insert(onConflict = OnConflictStrategy.REPLACE)
        fun putAll(markers: List<MarkerEntity>)

        @Query("DELETE FROM `markers`")
        fun reset()
    }
}
