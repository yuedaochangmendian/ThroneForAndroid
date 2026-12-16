package io.nekohasekai.sagernet.coui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.InputPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.backup.BackupRestore
import io.nekohasekai.sagernet.database.backup.ThrBackup
import io.nekohasekai.sagernet.database.backup.WebDavBackup
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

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
    val serverConfigured = server.isNotBlank()

    var editField by remember { mutableStateOf<WebDavField?>(null) }
    var testing by remember { mutableStateOf(false) }
    var lastTestAt by remember { mutableStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }

    var backups by remember { mutableStateOf<List<WebDavBackup.Entry>>(emptyList()) }
    var backupsLoaded by remember { mutableStateOf(false) }
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf<String?>(null) }
    var listDirectory by remember { mutableStateOf("") }
    var refreshTick by remember { mutableStateOf(0) }
    var loadGeneration by remember { mutableStateOf(0) }

    var detailEntry by remember { mutableStateOf<WebDavBackup.Entry?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupRestore.Loaded?>(null) }
    var restoring by remember { mutableStateOf(false) }

    // A downloaded backup waits in a temporary database: drop it when the page goes away untouched.
    DisposableEffect(Unit) {
        onDispose { pendingRestore?.discard() }
    }

    LaunchedEffect(refreshTick) {
        val dav = try {
            WebDavBackup.configured()
        } catch (e: Exception) {
            listError = e.readableMessage
            return@LaunchedEffect
        }
        if (dav == null) {
            backups = emptyList()
            backupsLoaded = true
            listError = null
            return@LaunchedEffect
        }
        listDirectory = dav.directory.toString()
        listLoading = true
        listError = null
        val generation = loadGeneration + 1
        loadGeneration = generation
        runOnDefaultDispatcher {
            val result = runCatching { dav.list() }
            onMainDispatcher {
                if (generation != loadGeneration) return@onMainDispatcher
                listLoading = false
                backupsLoaded = true
                result.onSuccess { backups = it }.onFailure {
                    backups = emptyList()
                    listError = it.readableMessage
                }
            }
        }
    }

    fun testConnection() {
        if (testing) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTestAt < 1000L) return
        lastTestAt = now
        testing = true
        runOnDefaultDispatcher {
            val result = try {
                val dav = WebDavBackup.configured()
                    ?: throw IOException(context.getString(R.string.webdav_server_empty))
                dav.check()
                context.getString(R.string.webdav_test_success)
            } catch (e: Exception) {
                context.getString(R.string.webdav_test_failed, e.readableMessage)
            }
            onMainDispatcher {
                testing = false
                message = result
            }
        }
    }

    fun download(entry: WebDavBackup.Entry) {
        if (restoring) return
        restoring = true
        runOnDefaultDispatcher {
            val result = runCatching {
                val dav = WebDavBackup.configured()
                    ?: throw IOException(context.getString(R.string.webdav_server_empty))
                dav.download(entry)
            }
            onMainDispatcher {
                restoring = false
                result.onSuccess { loaded ->
                    if (!BackupRestore.available(loaded.contents).any()) {
                        loaded.discard()
                        message = context.getString(R.string.backup_error_nothing)
                    } else {
                        pendingRestore = loaded
                    }
                }.onFailure {
                    message = context.getString(R.string.webdav_restore_failed, it.readableMessage)
                }
            }
        }
    }

    fun restore(loaded: BackupRestore.Loaded, choice: BackupRestore.Choice) {
        pendingRestore = null
        if (restoring) {
            loaded.discard()
            return
        }
        restoring = true
        runOnDefaultDispatcher {
            val wasRunning = DataStore.serviceState.started
            val result = runCatching {
                if (wasRunning) {
                    SagerNet.stopService()
                    withTimeoutOrNull(5000L) {
                        while (DataStore.serviceState.canStop ||
                            DataStore.serviceState == BaseService.State.Stopping
                        ) {
                            delay(100L)
                        }
                    }
                }
                BackupRestore.restore(loaded, choice)
            }
            if (wasRunning) runCatching { SagerNet.startService() }
            onMainDispatcher {
                restoring = false
                result.onSuccess { warnings ->
                    val text = context.getString(R.string.webdav_restore_complete) +
                        if (warnings.isEmpty()) "" else "\n\n" + warnings.joinToString("\n") { "• $it" }
                    message = text
                    refreshTick++
                }.onFailure {
                    loaded.discard()
                    message = context.getString(R.string.backup_restore_failed, it.readableMessage)
                }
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
                    hint = if (field == WebDavField.DeviceName) defaultDeviceName else null,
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
                            ?: loaded.discard()
                    },
                    onDismiss = {
                        pendingRestore = null
                        loaded.discard()
                    },
                )
            }
            val text = message
            if (text != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.webdav_settings),
                    summary = text,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = null,
                    onConfirm = { message = null },
                    onDismiss = { message = null },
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
                            summary = server.ifEmpty { stringResource(androidx.preference.R.string.not_set) },
                            onClick = { editField = WebDavField.Server },
                        )
                    }
                    item(key = "username") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_username),
                            summary = username.ifEmpty { stringResource(androidx.preference.R.string.not_set) },
                            onClick = { editField = WebDavField.Username },
                        )
                    }
                    item(key = "password") {
                        BasicComponent(
                            title = stringResource(R.string.webdav_password),
                            summary = if (password.isEmpty()) {
                                stringResource(androidx.preference.R.string.not_set)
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
                            BasicComponent(
                                title = stringResource(R.string.webdav_listing),
                                enabled = false,
                            )
                        }
                    } else {
                        val error = listError
                        if (restoring) {
                            item(key = "restoring") {
                                BasicComponent(
                                    title = stringResource(R.string.webdav_downloading),
                                    enabled = false,
                                )
                            }
                        } else if (error != null) {
                            item(key = "error") {
                                BasicComponent(
                                    title = stringResource(R.string.webdav_restore_failed, error),
                                    enabled = false,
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
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) {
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

/** A one-field editor: the password field is masked, the others are plain single-line text. */
@Composable
private fun WebDavTextDialog(
    title: String,
    initial: String,
    password: Boolean,
    hint: String? = null,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = title,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 16.dp)) {
                InputPreference(
                    value = value,
                    onValueChange = { value = it },
                    title = title,
                    hint = hint ?: "",
                    showPasswordToggle = password,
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
                onClick = { onSave(value) },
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

private fun webDavDetailText(context: android.content.Context, entry: WebDavBackup.Entry, strings: DeviceStrings): String {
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

private fun backupTitle(context: android.content.Context, entry: WebDavBackup.Entry, device: String): String =
    "${backupDate(context, entry)} · $device"

private fun backupDate(context: android.content.Context, entry: WebDavBackup.Entry): String = if (entry.createdAt > 0) {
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
    context: android.content.Context,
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
