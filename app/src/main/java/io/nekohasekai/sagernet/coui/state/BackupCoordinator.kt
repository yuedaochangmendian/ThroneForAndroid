package io.nekohasekai.sagernet.coui.state

import android.content.Context
import android.content.Intent
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.database.backup.ThrBackup
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.launchCustomTab
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared service lifecycle around a backup restore: a restore writes the live database, so the running
 * service is stopped and waited for first, and a timeout aborts the restore instead of replacing tables
 * under a core that is still reading them. After a restore the appearance/settings flows are re-read.
 */
object BackupCoordinator {

    class ServiceStopTimeoutException : Exception("service did not stop in time")

    fun isServiceRunning(): Boolean {
        val state = DataStore.serviceState
        return state.started || state.canStop || state == BaseService.State.Stopping
    }

    /**
     * Stops the service when it is up and waits up to [timeoutMs] for it to stop. Returns whether it
     * was running (so the caller restarts it afterwards); throws [ServiceStopTimeoutException] on timeout.
     */
    suspend fun stopServiceForRestore(timeoutMs: Long = 5000L): Boolean {
        if (!isServiceRunning()) return false
        SagerNet.stopService()
        val stopped = withTimeoutOrNull(timeoutMs) {
            while (isServiceRunning()) delay(100L)
            true
        } ?: false
        if (!stopped) throw ServiceStopTimeoutException()
        return true
    }

    /** Re-reads the appearance/settings state after the database changed. */
    fun applyRestoredState() {
        CouiAppearance.reload()
        SettingsRevision.bump()
    }

    /** Restarts a service that was stopped for a restore. */
    fun restartAfterRestore(wasRunning: Boolean) {
        if (!wasRunning) return
        runCatching { SagerNet.startService() }
    }

    /** A readable message for a restore failure (format errors get the same texts the View screen used). */
    fun describeRestoreFailure(e: Throwable): String = when (e) {
        is ThrBackup.FormatException -> when (e.kind) {
            ThrBackup.Kind.NOT_BACKUP -> app.getString(R.string.backup_error_not_backup)
            ThrBackup.Kind.UNSUPPORTED_VERSION ->
                app.getString(R.string.backup_error_version, e.version.toInt())
            ThrBackup.Kind.CORRUPT -> app.getString(R.string.backup_error_corrupt)
        }

        is ServiceStopTimeoutException ->
            app.getString(R.string.connection_test_timeout_error)

        else -> e.readableMessage
    }

    fun restoreFailure(context: Context, e: Throwable): String =
        context.getString(R.string.backup_restore_failed, describeRestoreFailure(e))

    fun webDavRestoreFailure(context: Context, e: Throwable): String =
        context.getString(R.string.webdav_restore_failed, describeRestoreFailure(e))

    fun restoredWithWarnings(context: Context, complete: String, warnings: List<String>): String =
        complete + if (warnings.isEmpty()) "" else
            "\n\n" + warnings.joinToString("\n") { "• $it" }

    /**
     * Opens the release/help page in a Custom Tab when available, else an implicit browser intent;
     * returns false when no browser could be found.
     */
    fun openExternalPage(context: Context, url: String): Boolean = try {
        context.launchCustomTab(url)
        true
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Mirrors MainActivity.applyHideFromRecentApps for the settings row. */
    fun applyHideFromRecentApps(context: Context, hide: Boolean) {
        try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return
            val task = manager.appTasks.firstOrNull() ?: return
            task.setExcludeFromRecents(hide)
        } catch (e: Exception) {
            Logs.w("Failed to set excludeFromRecents", e)
        }
    }
}
