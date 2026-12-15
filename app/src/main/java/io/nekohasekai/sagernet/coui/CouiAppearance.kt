package io.nekohasekai.sagernet.coui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceDataStore
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.theme.LocalCouiDarkTheme
import io.nekohasekai.sagernet.coui.kit.LocalCouiBlurEnabled
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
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
}

/**
 * Follows the system battery saver (night mode 3, "follow battery saver"): the power manager's state at
 * composition plus every ACTION_POWER_SAVE_MODE_CHANGED broadcast while composed.
 */
@Composable
private fun rememberPowerSaveMode(): Boolean {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    var powerSave by remember(power) { mutableStateOf(power?.isPowerSaveMode == true) }
    DisposableEffect(context, power) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                    powerSave = power?.isPowerSaveMode == true
                }
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose { context.unregisterReceiver(receiver) }
    }
    return powerSave
}

/** Resolves the host dark flag from the stored night mode (0 follows the system, 3 the battery saver). */
@Composable
fun rememberCouiDarkTheme(): Boolean {
    CouiAppearance.install()
    val night by CouiAppearance.night.collectAsState()
    val powerSave = rememberPowerSaveMode()
    return when (night) {
        1 -> true
        2 -> false
        3 -> powerSave
        else -> isSystemInDarkTheme()
    }
}

private val CouiLightColors = lightColorScheme(
    primary = Color(0xFF3482FF), onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF001B3D),
    secondary = Color(0xFF5C9DFF), tertiary = Color(0xFF5C9DFF),
    background = Color(0xFFF0F1F2), onBackground = Color(0xFF1A1C1E),
    surface = Color.White, onSurface = Color(0xFF1A1C1E),
    surfaceBright = Color.White, surfaceVariant = Color(0xFFE1E2E5),
    onSurfaceVariant = Color(0xFF44474A), outlineVariant = Color(0x1F000000),
)

private val CouiDarkColors = darkColorScheme(
    primary = Color(0xFF277AF7), onPrimary = Color.White,
    primaryContainer = Color(0xFF00468C), onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF8AB4F8), tertiary = Color(0xFF5C9DFF),
    background = Color.Black, onBackground = Color(0xE6FFFFFF),
    surface = Color(0xFF1E1E1E), onSurface = Color(0xE6FFFFFF),
    surfaceBright = Color(0xFF333333), surfaceVariant = Color(0xFF333333),
    onSurfaceVariant = Color(0x8AFFFFFF), outlineVariant = Color(0x33FFFFFF),
)

/** Resolves the Material 3 colour scheme: Monet wallpaper colours when enabled, COUI blue otherwise. */
@Composable
fun rememberCouiColorScheme(dark: Boolean): ColorScheme {
    CouiAppearance.install()
    val monet by CouiAppearance.monet.collectAsState()
    val context = LocalContext.current
    return remember(dark, monet, context) {
        if (monet) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (dark) CouiDarkColors else CouiLightColors
        }
    }
}

/**
 * The root theme: Material 3 (COUI-Kit `CouiMaterial3Style` path, Monet preserved), the host dark
 * flag for COUI components, the blur switch, and the window backdrop source for menus/dialogs/sheets.
 */
@Composable
fun CouiHostTheme(content: @Composable () -> Unit) {
    CouiAppearance.install()
    val dark = rememberCouiDarkTheme()
    val colors = rememberCouiColorScheme(dark)
    val blur by CouiAppearance.blur.collectAsState()
    val view = LocalView.current
    SideEffect {
        val activity = view.context as? android.app.Activity
        if (activity != null) {
            androidx.core.view.WindowCompat.getInsetsController(activity.window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalCouiDarkTheme provides dark,
            LocalCouiBlurEnabled provides blur,
        ) {
            ProvideCouiMenuBackdrop { modifier ->
                Box(modifier.fillMaxSize()) { content() }
            }
        }
    }
}

/** Whether the material blur is on (the appearance switch AND the device supports RuntimeShader). */
@Composable
fun rememberCouiBlurEnabled(): Boolean {
    CouiAppearance.install()
    val blur by CouiAppearance.blur.collectAsState()
    return blur
}
