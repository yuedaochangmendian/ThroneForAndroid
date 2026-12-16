package io.nekohasekai.sagernet.coui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import androidx.preference.PreferenceDataStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The appearance state the COUI theme reads: the night mode (0 follow system / 1 dark / 2 light),
 * Monet dynamic colour and the material-blur switch. Stored under the upstream keys so a restored
 * backup keeps working; the 24 legacy theme colours are gone (COUI blue / Monet only).
 */
object CouiAppearance {

    const val KEY_BLUR = "couiMaterialBlur"

    private val _night = MutableStateFlow(DataStore.nightTheme)
    val night: StateFlow<Int> = _night

    private val _monet = MutableStateFlow(DataStore.useSystemTheme)
    val monet: StateFlow<Boolean> = _monet

    private val _blur = MutableStateFlow(DataStore.configurationStore.getBoolean(KEY_BLUR, true))
    val blur: StateFlow<Boolean> = _blur

    private var installed = false

    /** Follows the configuration store so a change on any page (or a restore) re-themes at once. */
    fun install() {
        if (installed) return
        installed = true
        DataStore.configurationStore.registerChangeListener(object : OnPreferenceDataStoreChangeListener {
            override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
                when (key) {
                    io.nekohasekai.sagernet.Key.NIGHT_THEME -> _night.value = DataStore.nightTheme
                    io.nekohasekai.sagernet.Key.USE_SYSTEM_THEME -> _monet.value = DataStore.useSystemTheme
                    KEY_BLUR -> _blur.value = DataStore.configurationStore.getBoolean(KEY_BLUR, true)
                }
            }
        })
    }

    fun setNight(mode: Int) {
        DataStore.nightTheme = mode
        _night.value = mode
    }

    fun setMonet(enabled: Boolean) {
        DataStore.useSystemTheme = enabled
        _monet.value = enabled
    }

    fun setBlur(enabled: Boolean) {
        DataStore.configurationStore.putBoolean(KEY_BLUR, enabled)
        _blur.value = enabled
    }

    fun schemeMode(night: Int, monet: Boolean): ColorSchemeMode = when {
        monet && night == 1 -> ColorSchemeMode.MonetDark
        monet && night == 2 -> ColorSchemeMode.MonetLight
        monet -> ColorSchemeMode.MonetSystem
        night == 1 -> ColorSchemeMode.Dark
        night == 2 -> ColorSchemeMode.Light
        else -> ColorSchemeMode.System
    }
}

/** The current COUI colour scheme mode, re-read when the appearance settings change. */
@Composable
fun rememberCouiSchemeMode(): ColorSchemeMode {
    CouiAppearance.install()
    val night by CouiAppearance.night.collectAsStateWithLifecycle()
    val monet by CouiAppearance.monet.collectAsStateWithLifecycle()
    return CouiAppearance.schemeMode(night, monet)
}

/** Whether the material blur is on (the appearance switch AND the device supports RuntimeShader). */
@Composable
fun rememberCouiBlurEnabled(): Boolean {
    CouiAppearance.install()
    val blur by CouiAppearance.blur.collectAsStateWithLifecycle()
    return blur
}
