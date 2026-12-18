package io.nekohasekai.sagernet.coui.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.utils.BatteryOptimizations

/**
 * The first start: the notification permission (13+), then the battery-optimization exemption, each asked once.
 * The prompts are COUI dialogs the shell composes from [prompt]; the system permission / exemption sheets stay
 * system UI. Create it while the activity initialises. The prompt itself is saved/restored with the activity
 * state, so rotating while a dialog is up shows the same dialog again; "not now" only dismisses it and never
 * forces navigation to a settings page.
 */
class CouiFirstStart(
    private val activity: ComponentActivity,
    private val onMessage: ((String) -> Unit)? = null,
) {

    /** The prompt to compose, or null while a system sheet is up or the flow is done. */
    var prompt by mutableStateOf<Prompt?>(null)
        private set

    enum class Prompt { NOTIFICATION_RATIONALE, BATTERY }

    private val notificationPermission = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { askBattery() }

    private val batteryRequest = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (!BatteryOptimizations.isIgnoring(activity)) showLaterHint()
    }

    private val prefs by lazy { activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private var shown: Boolean
        get() {
            if (prefs.contains(KEY_SHOWN)) return prefs.getBoolean(KEY_SHOWN, false)
            val info = try {
                activity.packageManager.getPackageInfo(activity.packageName, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            val upgraded = info != null && info.lastUpdateTime > info.firstInstallTime
            return (DataStore.batteryPromptShown && upgraded).also { shown = it }
        }
        set(value) = prefs.edit().putBoolean(KEY_SHOWN, value).apply()

    /** Restores a prompt that was on screen before a configuration change / activity recreation. */
    fun restorePrompt(state: Bundle?) {
        val name = state?.getString(KEY_PROMPT) ?: return
        prompt = runCatching { Prompt.valueOf(name) }.getOrNull()
    }

    /** Saves the current prompt with the activity state. */
    fun savePrompt(outState: Bundle) {
        prompt?.let { outState.putString(KEY_PROMPT, it.name) }
    }

    fun start() {
        if (prompt != null) return
        if (shown) return
        if (Build.VERSION.SDK_INT >= 33 && !SagerNet.isTv &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            if (activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                prompt = Prompt.NOTIFICATION_RATIONALE
            } else {
                requestNotifications()
            }
        } else {
            askBattery()
        }
    }

    /** The composed dialog's confirm. */
    fun confirm() {
        when (prompt) {
            Prompt.NOTIFICATION_RATIONALE -> {
                prompt = null
                requestNotifications()
            }
            Prompt.BATTERY -> {
                prompt = null
                shown = true
                val intent = BatteryOptimizations.requestIntent(activity)
                if (intent == null) {
                    showLaterHint()
                    return
                }
                try {
                    batteryRequest.launch(intent)
                } catch (_: ActivityNotFoundException) {
                    showLaterHint()
                } catch (_: SecurityException) {
                    showLaterHint()
                }
            }
            null -> Unit
        }
    }

    /** The composed dialog's cancel / outside tap; "not now" never navigates away on its own. */
    fun dismiss() {
        when (prompt) {
            Prompt.NOTIFICATION_RATIONALE -> {
                prompt = null
                askBattery()
            }
            Prompt.BATTERY -> {
                prompt = null
                shown = true
                showLaterHint()
            }
            null -> Unit
        }
    }

    private fun requestNotifications() {
        try {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } catch (_: ActivityNotFoundException) {
            askBattery()
        }
    }

    private fun askBattery() {
        if (shown) return
        if (BatteryOptimizations.isIgnoring(activity)) {
            shown = true
            return
        }
        if (BatteryOptimizations.requestIntent(activity) == null) {
            shown = true
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return
        prompt = Prompt.BATTERY
    }

    private fun showLaterHint() {
        if (activity.isFinishing || activity.isDestroyed) return
        val message = activity.getString(R.string.battery_prompt_later)
        val show = onMessage
        if (show != null) show(message) else Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private companion object {
        const val PREFS = "first_start"
        const val KEY_SHOWN = "prompts_shown"
        const val KEY_PROMPT = "coui_first_start_prompt"
    }
}
