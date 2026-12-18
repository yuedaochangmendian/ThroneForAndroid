package io.nekohasekai.sagernet.coui.state

import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayLoadingDialog
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiOverlayDialog
import io.nekohasekai.sagernet.coui.ui.panelBlur
import io.nekohasekai.sagernet.database.backup.BackupExport
import io.nekohasekai.sagernet.database.backup.ThrBackup
import io.nekohasekai.sagernet.database.backup.WebDavBackup
import io.nekohasekai.sagernet.database.UnsupportedProfiles
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.BackupFragment
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The one-time upgrade cleanup of profiles the MiChongs core no longer supports (tasks 2.6 + 3.8):
 * scan -> export a full .thrbackup (upload to WebDAV when configured, else one SAF picker) -> prompt -> delete.
 * The state is process-wide Compose state so a rotation while the SAF picker is open keeps the flow.
 */
object UnsupportedProfileCleanupFlow {

    enum class Stage { NEED_SAF, WAITING_SAF, SAVING, UPLOADING, BACKUP_FAILED, CONFIRM_DELETE, DELETING }

    data class Item(val id: Long, val name: String, val type: String)

    var stage by mutableStateOf<Stage?>(null)
        private set
    var items by mutableStateOf<List<Item>>(emptyList())
        private set
    var backupError by mutableStateOf<String?>(null)
        private set
    var backupLocation by mutableStateOf<String?>(null)
        private set
    var backupSkipped by mutableStateOf(false)
        private set
    var deleteError by mutableStateOf<String?>(null)
        private set

    /** Set when the cleanup finished; the host shows it as a snackbar (or the fallback toast). */
    var completionMessage by mutableStateOf<String?>(null)
        private set

    fun consumeCompletionMessage() {
        completionMessage = null
    }

    @Volatile
    private var started = false

    /** Called once per process from the app's startup path (SagerNet / MainActivity). */
    fun start() {
        if (started) return
        started = true
        runOnDefaultDispatcher {
            val marked = runCatching { UnsupportedProfiles.isMarkedDone() }
                .onFailure { Logs.w("Unsupported profile scan failed", it) }
                .getOrNull()
            if (marked == null) {
                started = false
                return@runOnDefaultDispatcher
            }
            if (marked) return@runOnDefaultDispatcher
            val pending = runCatching { UnsupportedProfiles.findPending() }
                .onFailure { Logs.w("Unsupported profile scan failed", it) }
                .getOrNull()
            if (pending == null) {
                started = false
                return@runOnDefaultDispatcher
            }
            if (pending.isEmpty()) {
                // Nothing to remove: still clear the retired xray setting rows and mark the migration done once.
                runCatching {
                    UnsupportedProfiles.clearXraySettings()
                    UnsupportedProfiles.markDone()
                }.onFailure { Logs.w("Unsupported profile cleanup marker failed", it) }
                return@runOnDefaultDispatcher
            }
            val list = pending.map { Item(it.id, it.name.orEmpty(), it.type) }
            val dav = runCatching { WebDavBackup.configured() }.getOrNull()
            onMainDispatcher {
                items = list
                backupError = null
                backupLocation = null
                backupSkipped = false
                deleteError = null
                if (dav != null) {
                    stage = Stage.UPLOADING
                    uploadToWebDav(dav)
                } else {
                    stage = Stage.NEED_SAF
                }
            }
        }
    }

    /** The SAF picker is about to open; a recreated activity must not open a second one. */
    fun onSafLaunched() {
        if (stage == Stage.NEED_SAF) stage = Stage.WAITING_SAF
    }

    /** The SaveDocument result: null when the user cancelled or no picker was available. */
    fun onBackupSaved(uri: Uri?) {
        if (stage != Stage.WAITING_SAF) return
        if (uri == null) {
            backupError = app.getString(R.string.upgrade_cleanup_backup_cancelled)
            stage = Stage.BACKUP_FAILED
            return
        }
        stage = Stage.SAVING
        runOnDefaultDispatcher {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        BackupExport.write(FULL_SELECTION, out)
                    } ?: error("cannot write $uri")
                }
                uri.toString()
            }
            onMainDispatcher {
                result.onSuccess { location ->
                    backupLocation = location
                    backupSkipped = false
                    stage = Stage.CONFIRM_DELETE
                }.onFailure { e ->
                    Logs.w("Unsupported profile backup failed", e)
                    backupError = e.readableMessage
                    stage = Stage.BACKUP_FAILED
                }
            }
        }
    }

    /** Retries the full backup: WebDAV again when configured, else another SAF picker. */
    fun retryBackup() {
        if (stage != Stage.BACKUP_FAILED) return
        backupError = null
        runOnDefaultDispatcher {
            val dav = runCatching { WebDavBackup.configured() }.getOrNull()
            onMainDispatcher {
                if (stage != Stage.BACKUP_FAILED) return@onMainDispatcher
                if (dav != null) {
                    stage = Stage.UPLOADING
                    uploadToWebDav(dav)
                } else {
                    stage = Stage.NEED_SAF
                }
            }
        }
    }

    /** The explicit second confirmation to continue without a backup. */
    fun skipBackup() {
        if (stage != Stage.BACKUP_FAILED) return
        backupSkipped = true
        backupError = null
        stage = Stage.CONFIRM_DELETE
    }

    fun cancel() {
        stage = null
        backupError = null
        deleteError = null
    }

    fun confirmDelete() {
        if (stage != Stage.CONFIRM_DELETE) return
        val ids = items.map { it.id }
        val labels = items.joinToString(",") { "${it.id}:${it.type}" }
        val location = if (backupSkipped) "skipped" else backupLocation.orEmpty()
        deleteError = null
        stage = Stage.DELETING
        runOnDefaultDispatcher {
            val result = runCatching { UnsupportedProfiles.deleteProfiles(ids) }
            onMainDispatcher {
                result.onSuccess { outcome ->
                    if (outcome.ok) {
                        Logs.i("Unsupported profile cleanup: deleted ${outcome.deleted.size} profiles [$labels], backup=$location")
                        completionMessage = app.getString(R.string.upgrade_cleanup_deleted, outcome.deleted.size)
                        stage = null
                    } else {
                        val kept = outcome.kept.map { id ->
                            items.firstOrNull { it.id == id }?.let { item ->
                                item.name.trim().ifEmpty { item.type }
                            } ?: id.toString()
                        }
                        deleteError = kept.joinToString(", ").ifEmpty { "database error" }
                        stage = Stage.CONFIRM_DELETE
                    }
                }.onFailure { e ->
                    Logs.w("Unsupported profile cleanup failed", e)
                    deleteError = e.readableMessage
                    stage = Stage.CONFIRM_DELETE
                }
            }
        }
    }

    private suspend fun uploadToWebDav(dav: WebDavBackup) {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val file = File(app.cacheDir, "thrupload-${System.currentTimeMillis()}.thrbackup")
                try {
                    file.outputStream().use { BackupExport.write(FULL_SELECTION, it) }
                    val upload = dav.upload(file, FULL_PARTS)
                    upload.indexError?.let { Logs.w("Unsupported profile backup: WebDAV index not updated: $it") }
                    "WebDAV: ${upload.file}"
                } finally {
                    file.delete()
                }
            }
        }
        onMainDispatcher {
            result.onSuccess { name ->
                backupLocation = name
                backupSkipped = false
                stage = Stage.CONFIRM_DELETE
            }.onFailure { e ->
                Logs.w("Unsupported profile backup to WebDAV failed", e)
                backupError = e.readableMessage
                stage = Stage.BACKUP_FAILED
            }
        }
    }

    /** The confirmation text of the delete prompt; reads the Compose state it shows. */
    fun confirmSummary(): String {
        val names = items.take(10).joinToString("\n") { item ->
            val name = item.name.trim()
            if (name.isEmpty()) item.type else "$name (${item.type})"
        } + if (items.size > 10) "\n…" else ""
        val base = app.getString(R.string.upgrade_cleanup_confirm, items.size, names)
        val note = if (backupSkipped) {
            app.getString(R.string.upgrade_cleanup_backup_skipped)
        } else {
            app.getString(R.string.upgrade_cleanup_backup_saved, backupLocation.orEmpty())
        }
        val error = deleteError?.let { "\n\n" + app.getString(R.string.upgrade_cleanup_delete_failed, it) }.orEmpty()
        return base + "\n\n" + note + error
    }

    private val FULL_SELECTION = BackupExport.Selection(profiles = true, routes = true, settings = true, ipLists = true)
    private val FULL_PARTS = ThrBackup.Parts(profiles = true, routes = true, settings = true, ipLists = true)
}

/**
 * The cleanup dialogs and the one SAF picker trigger, composed by the launcher activity.
 * [onLaunchSave] launches the SaveDocument picker with the suggested file name; its result goes to
 * [UnsupportedProfileCleanupFlow.onBackupSaved].
 */
@Composable
fun UnsupportedProfileCleanupDialogs(
    onLaunchSave: (String) -> Unit,
    onMessage: ((String) -> Unit)? = null,
) {
    val stage = UnsupportedProfileCleanupFlow.stage
    val completion = UnsupportedProfileCleanupFlow.completionMessage
    LaunchedEffect(stage) {
        if (stage == UnsupportedProfileCleanupFlow.Stage.NEED_SAF) {
            UnsupportedProfileCleanupFlow.onSafLaunched()
            onLaunchSave(BackupFragment.fileName())
        }
    }
    LaunchedEffect(completion) {
        val message = completion ?: return@LaunchedEffect
        UnsupportedProfileCleanupFlow.consumeCompletionMessage()
        if (onMessage != null) {
            onMessage(message)
        } else {
            // Fallback until the host passes its root snackbar host; see the integration note in the report.
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }
    when (stage) {
        UnsupportedProfileCleanupFlow.Stage.BACKUP_FAILED -> {
            CouiOverlayDialog(
                title = stringResource(R.string.upgrade_cleanup_title),
                summary = stringResource(
                    R.string.upgrade_cleanup_backup_failed,
                    UnsupportedProfileCleanupFlow.backupError.orEmpty(),
                ),
                onDismissRequest = { UnsupportedProfileCleanupFlow.cancel() },
            ) {
                DialogButtonBar(
                    negative = DialogButtonBarAction(
                        text = stringResource(android.R.string.cancel),
                        onClick = { UnsupportedProfileCleanupFlow.cancel() },
                    ),
                    neutral = DialogButtonBarAction(
                        text = stringResource(R.string.upgrade_cleanup_skip_backup),
                        onClick = { UnsupportedProfileCleanupFlow.skipBackup() },
                    ),
                    positive = DialogButtonBarAction(
                        text = stringResource(R.string.dashboard_retry),
                        recommended = true,
                        onClick = { UnsupportedProfileCleanupFlow.retryBackup() },
                    ),
                )
            }
        }

        UnsupportedProfileCleanupFlow.Stage.CONFIRM_DELETE -> {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.upgrade_cleanup_title),
                summary = UnsupportedProfileCleanupFlow.confirmSummary(),
                confirmText = stringResource(R.string.delete),
                cancelText = stringResource(android.R.string.cancel),
                onConfirm = { UnsupportedProfileCleanupFlow.confirmDelete() },
                onDismiss = { UnsupportedProfileCleanupFlow.cancel() },
                destructive = true,
            )
        }

        UnsupportedProfileCleanupFlow.Stage.SAVING,
        UnsupportedProfileCleanupFlow.Stage.UPLOADING,
        UnsupportedProfileCleanupFlow.Stage.DELETING,
        -> {
            val blur = panelBlur(MaterialBlurDefaults::dialog)
            OverlayLoadingDialog(
                show = true,
                backgroundModifier = blur?.backgroundModifier ?: Modifier,
                text = stringResource(
                    if (stage == UnsupportedProfileCleanupFlow.Stage.UPLOADING) {
                        R.string.webdav_uploading
                    } else {
                        R.string.coui_loading
                    }
                ),
                backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
                onDismissRequest = {},
                materialStroke = blur != null,
                title = stringResource(R.string.upgrade_cleanup_title),
            )
        }

        else -> Unit
    }
}
