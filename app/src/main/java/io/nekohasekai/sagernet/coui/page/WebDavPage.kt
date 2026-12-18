package io.nekohasekai.sagernet.coui.page

import android.app.Activity
import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.BackupCoordinator
import io.nekohasekai.sagernet.coui.state.SettingsRevision
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiOverlayDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.backup.BackupRestore
import io.nekohasekai.sagernet.database.backup.ThrBackup
import io.nekohasekai.sagernet.database.backup.WebDavBackup
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.R
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * WebDAV settings in COUI: server / account / password / path / device name, a connection test and the
 * backup folder listing, with a restore that picks the available parts. All network calls run off the
 * main thread through [WebDavBackup]; restoring stops the service first, as the View screen did.
 */
@Composable
fun WebDavPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    SettingsRevision.install()
    val revision by SettingsRevision.version.collectAsStateWithLifecycle()

    val server = remember(revision) { DataStore.webdavServer.orEmpty() }
    val username = remember(revision) { DataStore.webdavUsername.orEmpty() }
    val password = remember(revision) { DataStore.webdavPassword.orEmpty() }
    val path = remember(revision) { DataStore.webdavPath.orEmpty() }
    val deviceName = remember(revision) { DataStore.deviceName }
    val defaultDeviceName = remember { DataStore.defaultDeviceName() }
    val notSet = stringResource(androidx.preference.R.string.not_set)
    val serverConfigured = server.isNotBlank()

    var editField by remember { mutableStateOf<WebDavField?>(null) }
    var testing by remember { mutableStateOf(false) }
    var lastTestAt by remember { mutableLongStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }

    var backups by remember { mutableStateOf<List<WebDavBackup.Entry>>(emptyList()) }
    var backupsLoaded by remember { mutableStateOf(false) }
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf<String?>(null) }
    var listDirectory by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }
    var loadGeneration by remember { mutableIntStateOf(0) }

    var detailEntry by remember { mutableStateOf<WebDavBackup.Entry?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupRestore.Loaded?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var recreateAfterMessage by rememberSaveable { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    // Latest downloaded-but-unconfirmed backup, so dispose drops it even after recomposition.
    val pendingHolder = remember { arrayOfNulls<BackupRestore.Loaded>(1) }
    val disposed = remember { booleanArrayOf(false) }

    fun clearPending(keep: BackupRestore.Loaded? = null) {
        val previous = pendingHolder[0]
        if (previous != null && previous !== keep) previous.discard()
        pendingHolder[0] = null
        pendingRestore = null
    }

    fun setPending(loaded: BackupRestore.Loaded) {
        clearPending()
        pendingHolder[0] = loaded
        pendingRestore = loaded
    }

    // A downloaded backup waits in a temporary database: cancel work and drop it when the page goes away.
    DisposableEffect(Unit) {
        onDispose {
            disposed[0] = true
            pendingHolder[0]?.discard()
            pendingHolder[0] = null
            pendingRestore = null
        }
    }

    LaunchedEffect(refreshTick) {
        val dav = try {
            WebDavBackup.configured()
        } catch (e: Exception) {
            listLoading = false
            backupsLoaded = true
            backups = emptyList()
            listError = e.readableMessage
            return@LaunchedEffect
        }
        if (dav == null) {
            backups = emptyList()
            backupsLoaded = true
            listLoading = false
            listError = null
            return@LaunchedEffect
        }
        listDirectory = dav.directory.toString()
        listLoading = true
        listError = null
        val generation = loadGeneration + 1
        loadGeneration = generation
        val result = try {
            Result.success(withContext(Dispatchers.IO) { dav.list() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        if (generation != loadGeneration) return@LaunchedEffect
        listLoading = false
        backupsLoaded = true
        result.onSuccess { backups = it }.onFailure {
            backups = emptyList()
            listError = it.readableMessage
        }
    }

    fun testConnection() {
        if (testing) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTestAt < 1000L) return
        lastTestAt = now
        testing = true
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val dav = WebDavBackup.configured()
                        ?: throw IOException(context.getString(R.string.webdav_server_empty))
                    dav.check()
                }
                context.getString(R.string.webdav_test_success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.getString(R.string.webdav_test_failed, e.readableMessage)
            }
            if (disposed[0]) return@launch
            testing = false
            message = result
        }
    }

    fun download(entry: WebDavBackup.Entry) {
        if (restoring) return
        restoring = true
        scope.launch {
            var downloaded: BackupRestore.Loaded? = null
            val result = try {
                withContext(Dispatchers.IO) {
                    val dav = WebDavBackup.configured()
                        ?: throw IOException(context.getString(R.string.webdav_server_empty))
                    dav.download(entry).also { downloaded = it }
                }
                Result.success(downloaded!!)
            } catch (e: CancellationException) {
                downloaded?.discard()
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (disposed[0]) {
                result.onSuccess { it.discard() }
                return@launch
            }
            restoring = false
            result.onSuccess { loaded ->
                if (!BackupRestore.available(loaded.contents).any()) {
                    loaded.discard()
                    message = context.getString(R.string.backup_error_nothing)
                } else {
                    setPending(loaded)
                }
            }.onFailure {
                message = context.getString(R.string.webdav_restore_failed, it.readableMessage)
            }
        }
    }

    fun restore(loaded: BackupRestore.Loaded, choice: BackupRestore.Choice) {
        clearPending(keep = loaded)
        if (disposed[0] || restoring) {
            loaded.discard()
            return
        }
        restoring = true
        scope.launch {
            var wasRunning = false
            try {
                // A stop timeout aborts the restore: never replace tables under a live core.
                withContext(Dispatchers.IO) {
                    if (BackupCoordinator.isServiceRunning()) {
                        wasRunning = true
                        BackupCoordinator.stopServiceForRestore()
                    }
                }
                val warnings = withContext(Dispatchers.IO) { BackupRestore.restore(loaded, choice) }
                BackupCoordinator.applyRestoredState()
                BackupCoordinator.restartAfterRestore(wasRunning)
                if (disposed[0]) return@launch
                restoring = false
                val complete = context.getString(R.string.webdav_restore_complete)
                message = BackupCoordinator.restoredWithWarnings(context, complete, warnings)
                recreateAfterMessage = true
                refreshTick++
            } catch (e: CancellationException) {
                runCatching { loaded.discard() }
                BackupCoordinator.applyRestoredState()
                BackupCoordinator.restartAfterRestore(wasRunning)
                throw e
            } catch (e: Exception) {
                runCatching { loaded.discard() }
                BackupCoordinator.restartAfterRestore(wasRunning)
                if (disposed[0]) return@launch
                restoring = false
                message = BackupCoordinator.webDavRestoreFailure(context, e)
            }
        }
    }

    CouiPage(
        title = stringResource(R.string.webdav_settings),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        overlays = {
            val field = editField
            if (field != null) {
                WebDavTextDialog(
                    title = stringResource(field.titleRes),
                    initial = remember(field) { field.read() },
                    password = field == WebDavField.Password,
                    validate = if (field == WebDavField.Server) ({ value -> webDavServerProblem(context, value) }) else null,
                    onDismiss = { editField = null },
                    onSave = { value ->
                        field.write(value)
                        editField = null
                    },
                )
            }
            val detail = detailEntry
            if (detail != null) {
                CouiConfirmDialog(
                    show = true,
                    title = backupTitle(context, detail, deviceLabel(detail)),
                    summary = webDavDetailText(context, detail, DeviceStrings(deviceLabel(detail), platformLabel(detail), partNames(detail))),
                    confirmText = stringResource(R.string.backup_restore),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = {
                        detailEntry = null
                        download(detail)
                    },
                    onDismiss = { detailEntry = null },
                )
            }
            val loaded = pendingRestore
            if (loaded != null) {
                val available = BackupRestore.available(loaded.contents)
                val options = restoreOptions(available)
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.backup_restore_title),
                    items = options.map { it.first },
                    onPick = { index ->
                        options.getOrNull(index)?.let { restore(loaded, it.second) }
                            ?: run {
                                clearPending(keep = loaded)
                                loaded.discard()
                            }
                    },
                    onDismiss = { clearPending() },
                )
            }
            val text = message
            if (text != null) {
                val closeMessage: () -> Unit = {
                    message = null
                    if (recreateAfterMessage) {
                        recreateAfterMessage = false
                        (context as? Activity)?.recreate()
                    }
                }
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.webdav_settings),
                    summary = text,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = null,
                    onConfirm = closeMessage,
                    onDismiss = closeMessage,
                )
            }
        },
    ) {
        item(key = "cat-config") { PreferenceCategory(title = stringResource(R.string.webdav_settings)) }
        item(key = "config") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "server") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_server),
                            summary = server.ifEmpty { notSet },
                            onClick = { editField = WebDavField.Server },
                        )
                    }
                    item(key = "username") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_username),
                            summary = username.ifEmpty { notSet },
                            onClick = { editField = WebDavField.Username },
                        )
                    }
                    item(key = "password") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_password),
                            summary = if (password.isEmpty()) {
                                notSet
                            } else {
                                "•".repeat(password.length.coerceAtMost(32))
                            },
                            onClick = { editField = WebDavField.Password },
                        )
                    }
                    item(key = "path") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_path),
                            summary = path.ifBlank { "Throne" },
                            onClick = { editField = WebDavField.Path },
                        )
                    }
                    item(key = "device-name") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_device_name),
                            summary = deviceName.trim().ifEmpty {
                                stringResource(R.string.webdav_device_name_default, defaultDeviceName)
                            },
                            onClick = { editField = WebDavField.DeviceName },
                        )
                    }
                    item(key = "test") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_test),
                            summary = if (testing) stringResource(R.string.webdav_testing) else null,
                            enabled = !testing,
                            onClick = { testConnection() },
                        )
                    }
                }
            }
        }
        item(key = "cat-cloud") { PreferenceCategory(title = stringResource(R.string.backup_webdav)) }
        item(key = "cloud") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "refresh") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_refresh),
                            enabled = serverConfigured && !listLoading,
                            onClick = {
                                if (serverConfigured && !listLoading) refreshTick++
                            },
                        )
                    }
                    if (!serverConfigured) {
                        item(key = "no-server") {
                            BasicComponent(
                                title = stringResource(R.string.webdav_server_empty),
                                enabled = false,
                            )
                        }
                    } else if (listLoading) {
                        item(key = "loading") {
                            Column(Modifier.fillMaxWidth()) {
                                BasicComponent(
                                    title = stringResource(R.string.webdav_listing),
                                    enabled = false,
                                )
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                    progress = null,
                                )
                            }
                        }
                    } else {
                        val error = listError
                        if (restoring) {
                            item(key = "restoring") {
                                Column(Modifier.fillMaxWidth()) {
                                    BasicComponent(
                                        title = stringResource(R.string.webdav_downloading),
                                        enabled = false,
                                    )
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                        progress = null,
                                    )
                                }
                            }
                        } else if (error != null) {
                            item(key = "error") {
                                BasicComponent(
                                    title = stringResource(R.string.webdav_restore_failed, error),
                                    titleColor = BasicComponentDefaults.titleColor(
                                        color = COUITheme.colorScheme.error,
                                    ),
                                )
                            }
                        } else if (backupsLoaded && backups.isEmpty()) {
                            item(key = "empty") {
                                BasicComponent(
                                    title = stringResource(R.string.webdav_no_backups, listDirectory),
                                    enabled = false,
                                )
                            }
                        }
                    }
                }
            }
        }
        items(backups, key = { it.file }) { entry ->
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "backup-${entry.file}") {
                        BasicComponent(
                            title = backupTitle(context, entry, deviceLabel(entry)),
                            summary = backupSummary(context, entry, platformLabel(entry), partNames(entry)),
                            enabled = !restoring,
                            onClick = { detailEntry = entry },
                        )
                    }
                }
            }
        }
    }
}

/** The editable settings rows; [read]/[write] bind to the same store keys the View screen used. */
private enum class WebDavField(val titleRes: Int) {
    Server(R.string.webdav_server),
    Username(R.string.webdav_username),
    Password(R.string.webdav_password),
    Path(R.string.webdav_path),
    DeviceName(R.string.webdav_device_name);

    fun read(): String = when (this) {
        Server -> DataStore.webdavServer.orEmpty()
        Username -> DataStore.webdavUsername.orEmpty()
        Password -> DataStore.webdavPassword.orEmpty()
        Path -> DataStore.webdavPath.orEmpty()
        DeviceName -> DataStore.deviceName
    }

    fun write(value: String) {
        when (this) {
            Server -> DataStore.webdavServer = value.trim()
            Username -> DataStore.webdavUsername = value
            Password -> DataStore.webdavPassword = value
            Path -> DataStore.webdavPath = value.trim()
            DeviceName -> DataStore.deviceName = value.trim()
        }
    }
}

/** Refuses plain HTTP/unknown schemes before WebDAV credentials are ever saved or sent. */
private fun webDavServerProblem(context: Context, value: String): String? {
    val text = value.trim()
    if (text.isEmpty()) return null
    if (text.startsWith("http://", ignoreCase = true)) {
        return context.getString(R.string.webdav_https_required)
    }
    if (!text.startsWith("https://", ignoreCase = true)) {
        return context.getString(R.string.webdav_https_prefix)
    }
    return if (text.toHttpUrlOrNull() == null) context.getString(R.string.webdav_invalid_url, text) else null
}

/** A one-field editor: the password field is masked, the others are plain single-line text. */
@Composable
private fun WebDavTextDialog(
    title: String,
    initial: String,
    password: Boolean,
    validate: ((String) -> String?)? = null,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    CouiOverlayDialog(
        title = title,
        summary = error,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp)) {
                TextField(
                    value = value,
                    onValueChange = { value = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = title,
                    singleLine = true,
                    showClearButton = true,
                    showPasswordToggle = password,
                    keyboardOptions = if (password) {
                        KeyboardOptions(keyboardType = KeyboardType.Password)
                    } else {
                        KeyboardOptions(keyboardType = KeyboardType.Uri)
                    },
                    visualTransformation = if (password) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                )
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = {
                    val problem = validate?.invoke(value)
                    if (problem != null) error = problem else onSave(value)
                },
            ),
        )
    }
}

/** The restore choices: everything that is available, then each available part on its own. */
@Composable
private fun restoreOptions(available: BackupRestore.Choice): List<Pair<String, BackupRestore.Choice>> {
    val labels = buildList {
        if (available.profiles) add(stringResource(R.string.backup_part_profiles))
        if (available.routes) add(stringResource(R.string.backup_part_routes))
        if (available.settings) add(stringResource(R.string.backup_part_settings))
        if (available.ipLists) add(stringResource(R.string.backup_part_ip_lists))
    }
    val options = ArrayList<Pair<String, BackupRestore.Choice>>()
    options += stringResource(R.string.webdav_restore_all, labels.joinToString(", ")) to available
    if (available.profiles) {
        options += stringResource(R.string.backup_part_profiles) to BackupRestore.Choice(true, false, false, false)
    }
    if (available.routes) {
        options += stringResource(R.string.backup_part_routes) to BackupRestore.Choice(false, true, false, false)
    }
    if (available.settings) {
        options += stringResource(R.string.backup_part_settings) to BackupRestore.Choice(false, false, true, false)
    }
    if (available.ipLists) {
        options += stringResource(R.string.backup_part_ip_lists) to BackupRestore.Choice(false, false, false, true)
    }
    return options
}

/** The already-resolved texts the View detail dialog showed, so the non-composable builder needs no strings. */
private class DeviceStrings(
    val device: String,
    val platform: String,
    val parts: String,
)

private fun webDavDetailText(context: Context, entry: WebDavBackup.Entry, strings: DeviceStrings): String {
    val details = listOfNotNull(
        context.getString(R.string.webdav_detail_device, strings.device),
        entry.platform.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.webdav_detail_platform, strings.platform) },
        entry.appVersion.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.webdav_detail_version, it) },
        strings.parts.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.webdav_detail_parts, it) },
        entry.size.takeIf { it >= 0 }?.let {
            context.getString(R.string.webdav_detail_size, Formatter.formatShortFileSize(context, it))
        },
        context.getString(R.string.webdav_detail_file, WebDavBackup.plain(entry.file)),
    ).joinToString("\n")
    val note = if (entry.indexed) "" else "\n\n" + context.getString(R.string.webdav_detail_unindexed)
    return details + note
}

private fun backupTitle(context: Context, entry: WebDavBackup.Entry, device: String): String =
    "${backupDate(context, entry)} · $device"

private fun backupDate(context: Context, entry: WebDavBackup.Entry): String = if (entry.createdAt > 0) {
    DateUtils.formatDateTime(
        context, entry.createdAt,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR or
        DateUtils.FORMAT_ABBREV_MONTH
    )
} else {
    context.getString(R.string.backup_unknown_date)
}

@Composable
private fun deviceLabel(entry: WebDavBackup.Entry): String {
    val name = entry.deviceName.ifEmpty { stringResource(R.string.webdav_unknown_device) }
    return if (entry.thisDevice) stringResource(R.string.webdav_this_device, name) else name
}

@Composable
private fun platformLabel(entry: WebDavBackup.Entry): String = when (entry.platform) {
    ThrBackup.PLATFORM_ANDROID -> stringResource(R.string.backup_platform_android)
    "winnt" -> stringResource(R.string.backup_platform_windows)
    "linux" -> stringResource(R.string.backup_platform_linux)
    "darwin" -> stringResource(R.string.backup_platform_macos)
    "" -> stringResource(R.string.backup_platform_unknown)
    else -> entry.platform
}

/** `<platform> · <version> · <parts> · <size>`; an unindexed file shows its name instead. */
private fun backupSummary(
    context: Context,
    entry: WebDavBackup.Entry,
    platform: String,
    parts: String,
): String = listOfNotNull(
    entry.platform.takeIf { it.isNotEmpty() }?.let { platform },
    entry.appVersion.takeIf { it.isNotEmpty() },
    parts.takeIf { it.isNotEmpty() },
    WebDavBackup.plain(entry.file).takeIf { !entry.indexed },
    entry.size.takeIf { it >= 0 }?.let { Formatter.formatShortFileSize(context, it) },
).joinToString(" · ")

@Composable
private fun partNames(entry: WebDavBackup.Entry): String = entry.parts.distinct().mapNotNull { part ->
    when (part) {
        WebDavBackup.PART_PROFILES -> stringResource(R.string.webdav_part_profiles)
        WebDavBackup.PART_ROUTES -> stringResource(R.string.webdav_part_routes)
        WebDavBackup.PART_SETTINGS -> stringResource(R.string.webdav_part_settings)
        WebDavBackup.PART_OTP -> stringResource(R.string.webdav_part_otp)
        WebDavBackup.PART_IP_LISTS -> stringResource(R.string.webdav_part_ip_lists)
        WebDavBackup.PART_ICONS -> stringResource(R.string.webdav_part_icons)
        else -> null
    }
}.joinToString(", ")
