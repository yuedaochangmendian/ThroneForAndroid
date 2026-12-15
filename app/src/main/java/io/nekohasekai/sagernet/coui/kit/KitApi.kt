package io.nekohasekai.sagernet.coui.kit

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiDialogMaterial
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.layout.CouiPageColors
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.menu.rememberCouiWindowBackdrop
import com.itos.coui.theme.CouiTheme

/** API-level gates for the COUI-Kit components that require Android 13 (33) / 14 (34). */
object ApiGate {
    val isApi33: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val isApi34: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** Runs [content] on API 33+ and [fallback] below. */
    @Composable
    fun api33(content: @Composable () -> Unit, fallback: @Composable () -> Unit = {}) {
        if (isApi33) content() else fallback()
    }

    /** Runs [content] on API 34+ and [fallback] below. */
    @Composable
    fun api34(content: @Composable () -> Unit, fallback: @Composable () -> Unit = {}) {
        if (isApi34) content() else fallback()
    }
}

/** The appearance switch: when off the host uses opaque surfaces instead of COUI's backdrop material. */
val LocalCouiBlurEnabled = staticCompositionLocalOf { true }

/** Remembers a floating renderer, null when unsupported or creation fails (host falls back to a flat bar). */
@Composable
fun rememberKitFloatingRenderer(): CouiFloatingRenderer? {
    if (!ApiGate.isApi34) return null
    return remember { runCatching { CouiFloatingRenderer() }.getOrNull() }
}

/** Remembers a standalone renderer for a single floating element (top bar button / FAB), or null. */
@Composable
fun rememberKitStandaloneRenderer(): CouiFloatingRenderer? {
    if (!ApiGate.isApi34) return null
    return remember { runCatching { CouiFloatingRenderer.standalone() }.getOrNull() }
}

/** Dialog material + window backdrop for the current window; both null when blur is off or API < 33. */
@Composable
fun rememberKitDialogMaterial(): Pair<CouiDialogMaterial?, CouiBackdrop?> {
    val backdrop = rememberCouiWindowBackdrop()
    val dark = CouiTheme.isDark
    val material = if (LocalCouiBlurEnabled.current && backdrop != null && CouiDialogDefaults.isMaterialSupported()) {
        CouiDialogDefaults.material(dark)
    } else {
        null
    }
    return material to backdrop
}

/** Shared COUI page colors / semantic helpers used by the host components. */
object KitColors {
    @Composable
    fun page(): CouiPageColors = CouiPageDefaults.themeColors()

    @Composable
    fun accent(): Color = CouiTheme.colorScheme.accent

    @Composable
    fun background(): Color = CouiTheme.colorScheme.background

    @Composable
    fun warning(): Color = if (CouiTheme.isDark) Color(0xFFFFB020) else Color(0xFFC75000)

    @Composable
    fun destructive(): Color = CouiDialogDefaults.colors(CouiTheme.isDark).destructive
}
