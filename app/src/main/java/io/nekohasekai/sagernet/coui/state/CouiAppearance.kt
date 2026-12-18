package io.nekohasekai.sagernet.coui.state

import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.preference.PreferenceDataStore
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.DarkStyle
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.broadcastReceiver
import io.nekohasekai.sagernet.utils.Theme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The appearance state the COUI theme reads: the night mode (0 follow system / 1 dark / 2 light /
 * 3 follow battery saver), Monet dynamic colour, the 2.2 dark-style override and the material-blur
 * switch. Stored under the upstream keys so a restored backup keeps working; the 24 legacy theme
 * colours are gone (COUI blue / Monet only).
 */
object CouiAppearance {

    const val KEY_BLUR = "couiMaterialBlur"
    const val KEY_DARK_STYLE = "dark_style"

    private val _night = MutableStateFlow(DataStore.nightTheme)
    val night: StateFlow<Int> = _night

    private val _monet = MutableStateFlow(DataStore.useSystemTheme)
    val monet: StateFlow<Boolean> = _monet

    private val _blur = MutableStateFlow(DataStore.configurationStore.getBoolean(KEY_BLUR, true))
    val blur: StateFlow<Boolean> = _blur

    /** null follows the system dark style; otherwise the explicit COUI 2.2 dark style. */
    private val _darkStyle = MutableStateFlow(readDarkStyle())
    val darkStyle: StateFlow<DarkStyle?> = _darkStyle

    /** Battery saver state, registered only while nightTheme is the "follow battery saver" mode. */
    private val _powerSave = MutableStateFlow(SagerNet.power.isPowerSaveMode)
    val powerSave: StateFlow<Boolean> = _powerSave

    private var installed = false
    private var powerReceiver: BroadcastReceiver? = null

    /** Follows the configuration store so a change on any page (or a restore) re-themes at once. */
    fun install() {
        if (installed) return
        installed = true
        DataStore.configurationStore.registerChangeListener(object : OnPreferenceDataStoreChangeListener {
            override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
                when (key) {
                    Key.NIGHT_THEME -> {
                        _night.value = DataStore.nightTheme
                        syncPowerReceiver()
                    }

                    Key.USE_SYSTEM_THEME -> _monet.value = DataStore.useSystemTheme
                    KEY_BLUR -> _blur.value = DataStore.configurationStore.getBoolean(KEY_BLUR, true)
                    KEY_DARK_STYLE -> _darkStyle.value = readDarkStyle()
                }
            }
        })
        syncPowerReceiver()
    }

    /** Re-reads every appearance value after a backup restore (the store may have replaced them). */
    fun reload() {
        _night.value = DataStore.nightTheme
        _monet.value = DataStore.useSystemTheme
        _blur.value = DataStore.configurationStore.getBoolean(KEY_BLUR, true)
        _darkStyle.value = readDarkStyle()
        _powerSave.value = SagerNet.power.isPowerSaveMode
        syncPowerReceiver()
    }

    /**
     * The battery-saver receiver exists only while nightTheme asks to follow it, so switching back to
     * another night mode unregisters it cleanly (and a process that starts in another mode never
     * registers one).
     */
    private fun syncPowerReceiver() {
        val needed = DataStore.nightTheme == Theme.NIGHT_AUTO_BATTERY
        if (needed && powerReceiver == null) {
            try {
                _powerSave.value = SagerNet.power.isPowerSaveMode
                val receiver = broadcastReceiver { _, _ ->
                    _powerSave.value = SagerNet.power.isPowerSaveMode
                }
                ContextCompat.registerReceiver(
                    app,
                    receiver,
                    IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                powerReceiver = receiver
            } catch (_: Exception) {
                powerReceiver = null
            }
        } else if (!needed) {
            powerReceiver?.let { receiver ->
                runCatching { app.unregisterReceiver(receiver) }
            }
            powerReceiver = null
        }
    }

    fun setNight(mode: Int) {
        DataStore.nightTheme = mode
        _night.value = mode
        syncPowerReceiver()
    }

    fun setMonet(enabled: Boolean) {
        DataStore.useSystemTheme = enabled
        _monet.value = enabled
    }

    fun setBlur(enabled: Boolean) {
        DataStore.configurationStore.putBoolean(KEY_BLUR, enabled)
        _blur.value = enabled
    }

    fun setDarkStyle(style: DarkStyle?) {
        DataStore.configurationStore.putString(KEY_DARK_STYLE, style?.storageKey())
        _darkStyle.value = style
    }

    private fun readDarkStyle(): DarkStyle? = when (DataStore.configurationStore.getString(KEY_DARK_STYLE)) {
        "enhanced" -> DarkStyle.Enhanced
        "medium" -> DarkStyle.Medium
        "gentle" -> DarkStyle.Gentle
        else -> null
    }

    private fun DarkStyle.storageKey(): String = when (this) {
        DarkStyle.Enhanced -> "enhanced"
        DarkStyle.Medium -> "medium"
        DarkStyle.Gentle -> "gentle"
    }

    /**
     * Maps the raw mode, Monet and saver state to the COUI scheme mode: 0 follows the system, 1 is
     * dark, 2 is light and 3 resolves to dark while battery saver is on, light otherwise (the same
     * semantics as Theme.usingNightMode, including the Monet dark/light pairing).
     */
    fun schemeMode(
        night: Int,
        monet: Boolean,
        powerSave: Boolean = SagerNet.power.isPowerSaveMode,
    ): ColorSchemeMode = when (night) {
        1 -> if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
        2 -> if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        Theme.NIGHT_AUTO_BATTERY ->
            if (powerSave) {
                if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
            } else {
                if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
            }

        else -> if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    }
}

/** The current COUI colour scheme mode, re-read when the appearance settings change. */
@Composable
fun rememberCouiSchemeMode(): ColorSchemeMode {
    CouiAppearance.install()
    val night by CouiAppearance.night.collectAsStateWithLifecycle()
    val monet by CouiAppearance.monet.collectAsStateWithLifecycle()
    val powerSave by CouiAppearance.powerSave.collectAsStateWithLifecycle()
    return CouiAppearance.schemeMode(night, monet, powerSave)
}

/** The persisted COUI 2.2 dark style override (null follows the system dark style). */
@Composable
fun rememberCouiDarkStyle(): DarkStyle? {
    CouiAppearance.install()
    val darkStyle by CouiAppearance.darkStyle.collectAsStateWithLifecycle()
    return darkStyle
}

/** Whether the material blur is on (the appearance switch AND the device supports RuntimeShader). */
@Composable
fun rememberCouiBlurEnabled(): Boolean {
    CouiAppearance.install()
    val blur by CouiAppearance.blur.collectAsStateWithLifecycle()
    return blur && isRuntimeShaderSupported()
}
