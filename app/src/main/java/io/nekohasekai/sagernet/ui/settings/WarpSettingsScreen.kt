package io.nekohasekai.sagernet.ui.settings

import android.content.Context
import android.util.AttributeSet
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceDataStore
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import io.nekohasekai.sagernet.ktx.needReload
import io.nekohasekai.sagernet.ktx.runOnMainDispatcher
import io.nekohasekai.sagernet.outbound.config.ExitThrough
import io.nekohasekai.sagernet.ui.profile.ProfileSettingsActivity
import io.nekohasekai.sagernet.matsuri.ui.SimpleMenuPreference

/**
 * Routing Settings › Exit: the desktop Exit tab (dialog_manage_routes.cpp), saved as it is edited: exit_through and the
 * WARP settings, which only shape the generated config while WARP is the exit.
 */
class WarpSettingsFragment : SettingsScreenFragment(R.xml.settings_warp) {

    override fun beforeInflate() {
        // The exit row reads exit_through as it is inflated.
        DataStore.migrateLegacyExit()
    }

    override fun bind() {
        val exit = pref<SimpleMenuPreference>(SettingsRegistry.EXIT_THROUGH.key)
        exit.entries = ExitThrough.entries.map { exitLabel(requireContext(), it) }.toTypedArray()
        exit.entryValues = ExitThrough.entries.map { it.value }.toTypedArray()
        exit.summaryProvider = Preference.SummaryProvider<SimpleMenuPreference> {
            exitLabel(requireContext(), ExitThrough.of(it.value))
        }
        exit.setOnPreferenceChangeListener { _, newValue ->
            val chosen = ExitThrough.of(newValue as String)
            if (newValue != exit.value) {
                // Stored before the reload reads it; returning true stores it again.
                DataStore.exitThrough = chosen
                if (DataStore.serviceState.started) SagerNet.reloadService()
            }
            true
        }

        val wireGuard = pref<PreferenceCategory>(KEY_WIREGUARD)
        val masque = pref<PreferenceCategory>(KEY_MASQUE)
        val mode = pref<SimpleMenuPreference>(SettingsRegistry.WARP_MODE.key)
        fun showMode(value: String?) {
            masque.isVisible = value == TUNNEL_MASQUE
            wireGuard.isVisible = !masque.isVisible
        }
        showMode(mode.value)
        mode.setOnPreferenceChangeListener { _, newValue ->
            showMode(newValue as String)
            reloadIfEnabled()
            true
        }
        for (setting in listOf(
            SettingsRegistry.WARP_EP, SettingsRegistry.WARP_PRIVATE_KEY, SettingsRegistry.WARP_PUBLIC_KEY,
            SettingsRegistry.WARP_MASQUE_EP, SettingsRegistry.WARP_MASQUE_PRIVATE_KEY,
            SettingsRegistry.WARP_MASQUE_PEER_PUBLIC_KEY, SettingsRegistry.WARP_MASQUE_SNI,
        )) trimmedText(setting.key)
        for (setting in listOf(SettingsRegistry.WARP_PRIVATE_KEY, SettingsRegistry.WARP_MASQUE_PRIVATE_KEY)) {
            pref<EditTextPreference>(setting.key).summaryProvider = ProfileSettingsActivity.PasswordSummaryProvider
        }
        for (setting in listOf(
            SettingsRegistry.WARP_IFC_ADDRS, SettingsRegistry.WARP_RESERVED, SettingsRegistry.WARP_MASQUE_IFC_ADDRS,
        )) itemList(setting.key)

        val httpMode = pref<SimpleMenuPreference>(SettingsRegistry.WARP_MASQUE_HTTP_MODE.key)
        httpMode.setOnPreferenceChangeListener { _, _ ->
            reloadIfEnabled()
            true
        }

    }

    private fun reloadIfEnabled() {
        if (DataStore.isWarpExit) needReload()
    }

    private fun trimmedText(key: String) {
        val preference = pref<EditTextPreference>(key)
        preference.setOnPreferenceChangeListener { _, newValue ->
            val raw = newValue?.toString().orEmpty()
            val value = raw.trim()
            if (value != preference.text) reloadIfEnabled()
            if (value != raw) {
                preference.text = value
                return@setOnPreferenceChangeListener false
            }
            true
        }
    }

    /** One item per line; commas separate items too, as in the desktop's single-line fields. */
    private fun itemList(key: String) {
        val preference = pref<StringListPreference>(key)
        preference.setOnPreferenceChangeListener { _, newValue ->
            val text = newValue?.toString().orEmpty().split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }
                .joinToString("\n")
            if (text != preference.text) {
                preference.text = text
                reloadIfEnabled()
            }
            false
        }
    }

    companion object {
        private const val KEY_WIREGUARD = "warpWireGuard"
        private const val KEY_MASQUE = "warpMasque"
        private const val TUNNEL_MASQUE = "masque"

        fun exitLabel(context: Context, exit: ExitThrough): String = when (exit) {
            ExitThrough.SERVER -> context.getString(R.string.exit_server)
            ExitThrough.WARP -> exit.displayName
        }
    }
}

/**
 * The Settings › Routing row of the Exit screen, summarised as the exit, with the WARP mode while WARP is the exit;
 * the summary follows changes made elsewhere (the route quick switch toggles WARP).
 */
class WarpEntryPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : Preference(context, attrs), OnPreferenceDataStoreChangeListener {

    override fun getSummary(): CharSequence {
        val exit = DataStore.exitThrough
        val label = WarpSettingsFragment.exitLabel(context, exit)
        return if (exit == ExitThrough.WARP) "$label · ${modeName(DataStore.warpMode)}" else label
    }

    private fun modeName(mode: String): String = context.getString(
        when (mode) {
            "masque" -> R.string.warp_mode_masque
            "amnezia" -> R.string.warp_mode_amnezia
            else -> R.string.warp_mode_wireguard
        }
    )

    override fun onAttached() {
        super.onAttached()
        DataStore.configurationStore.registerChangeListener(this)
    }

    override fun onDetached() {
        DataStore.configurationStore.unregisterChangeListener(this)
        super.onDetached()
    }

    override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
        if (key == SettingsRegistry.EXIT_THROUGH.key || key == SettingsRegistry.WARP_MODE.key) {
            runOnMainDispatcher { notifyChanged() }
        }
    }
}
