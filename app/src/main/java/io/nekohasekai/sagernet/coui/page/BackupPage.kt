package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.backup.BackupRestore
import io.nekohasekai.sagernet.database.backup.ThrBackup
import io.nekohasekai.sagernet.R

/**
 * Backup & restore: create a .thrbackup via SAF, restore one, and the WebDAV settings entry.
 * The actual IO runs in the activity's lifecycle (backupCreate / pending restore). A parsed backup
 * is never applied until this page shows what it contains and the user confirms.
 */
@Composable
fun BackupPage(
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onRestore: () -> Unit,
    onWebDav: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    busyText: String? = null,
    pendingRestore: BackupRestore.Loaded? = null,
    resultMessage: String? = null,
    resultTitle: String? = null,
    onConfirmRestore: (BackupRestore.Choice) -> Unit = {},
    onCancelRestore: () -> Unit = {},
    onDismissResult: () -> Unit = {},
) {
    CouiPage(
        title = stringResource(R.string.settings_backup),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        overlays = {
            val loaded = pendingRestore
            if (loaded != null) {
                val available = BackupRestore.available(loaded.contents)
                val parts = buildList {
                    if (available.profiles) add(stringResource(R.string.backup_part_profiles))
                    if (available.routes) add(stringResource(R.string.backup_part_routes))
                    if (available.settings) add(stringResource(R.string.backup_part_settings))
                    if (available.ipLists) add(stringResource(R.string.backup_part_ip_lists))
                }
                val created = loaded.contents.createdAt.ifEmpty { stringResource(R.string.backup_unknown_date) }
                val platform = backupPlatform(loaded.contents.platform)
                val device = loaded.contents.deviceName.trim()
                val header = if (device.isEmpty()) {
                    stringResource(R.string.backup_restore_header, created, platform)
                } else {
                    stringResource(R.string.backup_restore_header_device, created, device, platform)
                }
                val body = if (available.any()) {
                    listOf(
                        header,
                        parts.joinToString("\n") { "• $it" },
                        stringResource(R.string.backup_restore_warning),
                    ).joinToString("\n\n")
                } else {
                    stringResource(R.string.backup_error_nothing)
                }
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.backup_restore_title),
                    summary = body,
                    confirmText = stringResource(R.string.backup_restore),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = { if (available.any()) onConfirmRestore(available) else onCancelRestore() },
                    onDismiss = onCancelRestore,
                )
            }
            val message = resultMessage
            if (message != null) {
                CouiConfirmDialog(
                    show = true,
                    title = resultTitle ?: stringResource(R.string.backup_restore_title),
                    summary = message,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = null,
                    onConfirm = onDismissResult,
                    onDismiss = onDismissResult,
                )
            }
        },
    ) {
        val status = busyText
        if (busy && status != null) {
            item(key = "busy") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "busy-text") {
                            BasicComponent(title = status, enabled = false)
                        }
                    }
                }
            }
        }
        item(key = "cat-local") { PreferenceCategory(title = stringResource(R.string.settings_backup)) }
        item(key = "local") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "create") {
                        BasicComponent(
                            title = stringResource(R.string.backup_create),
                            enabled = !busy,
                            onClick = onCreate,
                        )
                    }
                    item(key = "restore") {
                        BasicComponent(
                            title = stringResource(R.string.backup_restore),
                            enabled = !busy,
                            onClick = onRestore,
                        )
                    }
                }
            }
        }
        item(key = "cat-cloud") { PreferenceCategory(title = stringResource(R.string.coui_webdav)) }
        item(key = "cloud") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "webdav") {
                        ArrowPreference(title = stringResource(R.string.webdav_settings), onClick = onWebDav)
                    }
                }
            }
        }
    }
}

@Composable
private fun backupPlatform(platform: String): String = when (platform) {
    ThrBackup.PLATFORM_ANDROID -> stringResource(R.string.backup_platform_android)
    "winnt" -> stringResource(R.string.backup_platform_windows)
    "linux" -> stringResource(R.string.backup_platform_linux)
    "darwin" -> stringResource(R.string.backup_platform_macos)
    "" -> stringResource(R.string.backup_platform_unknown)
    else -> platform
}
