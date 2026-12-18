package io.nekohasekai.sagernet.utils

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore

/**
 * Legacy View/notification theming entry points. The 24-colour Material matrix was removed with
 * the old View UI; every remaining View screen and notification uses the single COUI Material base.
 */
object Theme {

    /** Kept for the stored preference compatibility; the only supported theme is COUI. */
    const val COUI = 24

    const val NIGHT_AUTO_BATTERY = 3

    fun apply(context: Context) {
        context.setTheme(R.style.Theme_SagerNet_Coui)
    }

    fun applyDialog(context: Context) {
        context.setTheme(R.style.Theme_SagerNet_Dialog_Coui)
    }

    fun getTheme(): Int = R.style.Theme_SagerNet_Coui

    fun getDialogTheme(): Int = R.style.Theme_SagerNet_Dialog_Coui

    fun usingNightMode(): Boolean = usingNightMode(DataStore.nightTheme)

    fun usingNightMode(mode: Int): Boolean {
        return when (mode) {
            0 -> systemNightMode()
            1 -> true
            2 -> false
            else -> SagerNet.power.isPowerSaveMode
        }
    }

    // Not the app's resources: an activity handling uiMode gets AppCompat's night mode written into resources it
    // shares with the application, so those can keep a mode the system does not have.
    private fun systemNightMode(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /**
     * AppCompat gets the resolved mode instead of FOLLOW_SYSTEM / AUTO_BATTERY, so the resources it loads always match
     * the night mode the caller resolved; activities recreate on the resulting uiMode change (ThemedActivity).
     */
    fun applyNightTheme(mode: Int = DataStore.nightTheme) {
        AppCompatDelegate.setDefaultNightMode(
            if (usingNightMode(mode)) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )
    }

}
