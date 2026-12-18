package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.preference.PreferenceDataStore
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.overlay.OverlayInputDialog
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.ListPreferenceEntry
import io.github.suqi8.coui.kmp.preference.MultiSelectListPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingsBehavior
import io.nekohasekai.sagernet.coui.state.SettingValues
import io.nekohasekai.sagernet.coui.state.StoreValues
import io.nekohasekai.sagernet.coui.state.VirtualSettings
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.outbound.config.DnsServers
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.utils.BatteryOptimizations
import io.nekohasekai.sagernet.R

@Composable
internal fun settingDisabled(row: SettingRow): Boolean {
    val dependency = row.dependency ?: return false
    return !SettingValues.boolValue(dependency, false)
}

/** The XML row's 24dp leading icon, drawn with its own colours (no Compose tint). */
@Composable
internal fun SettingRowIcon(res: Int, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(id = res),
        contentDescription = null,
        modifier = modifier.size(24.dp),
        tint = Color.Unspecified,
    )
}

/** A row's leading-icon slot, or null when the XML row carries no icon. */
@Composable
internal fun settingStartAction(row: SettingRow): (@Composable () -> Unit)? {
    val res = row.iconRes ?: return null
    return { SettingRowIcon(res) }
}

/** The shared COUI dialog frame for the editors below; an error summary uses the COUI error colour. */
@Composable
private fun SettingDialog(
    title: String,
    summary: String?,
    error: String?,
    onDismissRequest: () -> Unit,
    customContent: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = title,
        summary = summary,
        summaryColor = if (error != null) COUITheme.colorScheme.error else DialogDefaults.summaryColor(),
        onDismissRequest = onDismissRequest,
        customContent = customContent,
    ) { content() }
}

/** A single-line COUI text field for dialog content (no preference-row padding of its own). */
@Composable
private fun CouiLineField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = label,
        singleLine = true,
        keyboardOptions = keyboardOptions,
    )
}

/**
 * A multi-line editor for the dialogs below: the COUI [TextField] grown to [minLines] and scrolling past [maxLines].
 * [InputPreference] is hard-wired to one line, so list/JSON/DNS editors cannot use it.
 */
@Composable
internal fun CouiMultilineField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    minLines: Int = 3,
    maxLines: Int = 8,
    monospace: Boolean = false,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = label,
        singleLine = false,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = if (monospace) {
            COUITheme.textStyles.bodyM.copy(fontFamily = FontFamily.Monospace)
        } else {
            COUITheme.textStyles.bodyM
        },
    )
}

/** Text/number editor with the registry's validator applied before commit. */
@Composable
internal fun SettingTextDialog(
    row: SettingRow,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    numeric: Boolean = false,
    multiline: Boolean = false,
) {
    var value by remember(row.key) {
        mutableStateOf(
            when {
                VirtualSettings.handles(row.key) -> VirtualSettings.text(row.key!!)
                // A string-list setting lives as a JSON array in the store; edit it one item per line.
                row.kind == SettingRow.Kind.LIST_TEXT -> SettingValues.listTextValue(row)
                else -> SettingValues.textValue(row)
            }
        )
    }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val password = SettingsBehavior.isPassword(row.key)
    val invalid = stringResource(R.string.invalid_value, value)
    val keyboard = when {
        password -> KeyboardOptions(keyboardType = KeyboardType.Password)
        numeric || SettingsBehavior.isNumeric(row.key) -> KeyboardOptions(keyboardType = KeyboardType.Number)
        else -> KeyboardOptions.Default
    }
    val submit: () -> Unit = {
        val key = row.key
        val text = if (password) value else value.trim()
        val problem = SettingsBehavior.validate(row, value)
        if (problem != null) {
            error = problem
        } else if (key != null && VirtualSettings.handles(key)) {
            // Validate only; the caller's onSave performs the single write.
            if (VirtualSettings.accepts(key, text)) onSave(text) else error = invalid
        } else {
            onSave(text)
        }
    }
    val summary = error ?: row.dialogMessage ?: row.summary
    if (multiline) {
        SettingDialog(
            title = row.title,
            summary = summary,
            error = error,
            onDismissRequest = onDismiss,
            customContent = {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    CouiMultilineField(value = value, onValueChange = { value = it; error = null }, label = row.title)
                }
            },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
                positive = DialogButtonBarAction(text = ok, recommended = true, onClick = submit),
            )
        }
    } else {
        val blur = panelBlur(MaterialBlurDefaults::dialog)
        OverlayInputDialog(
            show = true,
            value = value,
            onValueChange = { value = it; error = null },
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
            materialStroke = blur != null,
            title = row.title,
            summary = summary,
            summaryColor = if (error != null) COUITheme.colorScheme.error else DialogDefaults.summaryColor(),
            label = row.title,
            showPasswordToggle = password,
            keyboardOptions = keyboard,
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(text = ok, recommended = true, onClick = submit),
            onDismissRequest = onDismiss,
        )
    }
}

/** Build the entries/selected indices of a multi-select row. The COUI widget owns its own dialog. */
@Composable
internal fun SettingMultiRow(
    row: SettingRow,
    enabled: Boolean,
    revision: Long,
) {
    val entries = row.entries.ifEmpty { row.entryValues }
    val values = row.entryValues.ifEmpty { row.entries }
    val selected = remember(revision, row.key) {
        val chosen = SettingValues.stringSetValue(row)
        values.indices.filter { values[it] in chosen }.toSet()
    }
    // The notification template shows three buttons: at the cap the unchecked entries stop being selectable,
    // exactly as the View dialog disabled them (ServiceNotification.MAX_ACTIONS).
    val cap = if (row.key == "notificationActions") 3 else Int.MAX_VALUE
    val items = remember(entries, selected, cap) {
        entries.mapIndexed { i, text ->
            ListPreferenceEntry(text = text, enabled = i in selected || selected.size < cap)
        }
    }
    val summary = remember(revision, row.key) {
        row.entries.filterIndexed { i, _ -> i in selected }.joinToString(", ")
    }
    val confirm = stringResource(android.R.string.ok)
    val cancel = stringResource(android.R.string.cancel)
    MultiSelectListPreference(
        entries = items,
        selectedIndices = selected,
        onSelectedIndicesChange = { set: Set<Int> ->
            row.key?.let { key ->
                SettingValues.setStringSet(key, values.filterIndexed { i, _ -> i in set }.toSet())
            }
        },
        title = row.title,
        summary = summary.ifEmpty { row.summary },
        confirmButtonText = confirm,
        cancelButtonText = cancel,
        startAction = settingStartAction(row),
        enabled = enabled,
    )
}

/** DNS servers are stored as a comma list but edited as a list with presets and recent values. */
@Composable
internal fun SettingDnsDialog(
    row: SettingRow,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(row.key) { mutableStateOf(SettingValues.textValue(row)) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val hint = stringResource(R.string.dns_server_list_race)
    SettingDialog(
        title = row.title,
        summary = error ?: row.dialogMessage ?: row.summary,
        error = error,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp)) {
                CouiMultilineField(value = value, onValueChange = { value = it; error = null }, label = row.title)
                Text(
                    text = hint,
                    style = COUITheme.textStyles.caption,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = {
                    val normalized = DnsServers.normalizeDnsAddressList(value.replace('\n', ','))
                    val problem = SettingsBehavior.validate(row, normalized)
                    if (problem != null) {
                        error = problem
                    } else {
                        val before = SettingValues.textValue(row)
                        if (normalized != before) {
                            if (row.key == SettingsRegistry.REMOTE_DNS.key) {
                                io.nekohasekai.sagernet.database.DnsServerHistory.rememberRemote(normalized)
                            } else if (row.key == SettingsRegistry.DIRECT_DNS.key) {
                                io.nekohasekai.sagernet.database.DnsServerHistory.rememberDirect(normalized)
                            }
                        }
                        onSave(normalized); onDismiss()
                    }
                },
            ),
        )
    }
}

/** JSON text editor: validates the stored value as it is committed. */
@Composable
internal fun SettingJsonDialog(
    row: SettingRow,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(row.key) { mutableStateOf(SettingValues.textValue(row)) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val invalid = stringResource(R.string.raw_json_invalid)
    SettingDialog(
        title = row.title,
        summary = error ?: row.dialogMessage ?: row.summary,
        error = error,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp)) {
                CouiMultilineField(
                    value = value,
                    onValueChange = { value = it; error = null },
                    label = row.title,
                    minLines = 4,
                    maxLines = 10,
                    monospace = true,
                )
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = {
                    val text = value.trim()
                    val problem = SettingsBehavior.validate(row, text)
                    if (problem == null) onSave(text) else error = problem
                },
            ),
        )
    }
}

/** URL-test dialog: the URL plus concurrency and timeout, with the upstream validation rules. */
@Composable
internal fun SettingUrlTestDialog(
    row: SettingRow,
    onDismiss: () -> Unit,
    onSave: (String, Int, Int) -> Unit,
) {
    var url by remember(row.key) { mutableStateOf(SettingValues.textValue(row)) }
    var concurrent by remember { mutableStateOf(DataStore.testConcurrent.toString()) }
    var timeout by remember { mutableStateOf(DataStore.urlTestTimeoutMs.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val invalid = stringResource(R.string.invalid_value, "")
    val concurrencyLabel = stringResource(R.string.test_concurrency)
    val timeoutLabel = stringResource(R.string.connection_test_timeout)
    SettingDialog(
        title = row.title,
        summary = error ?: row.dialogMessage ?: row.summary,
        error = error,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp)) {
                CouiLineField(
                    value = url, onValueChange = { url = it; error = null }, label = row.title,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                CouiLineField(
                    value = concurrent, onValueChange = { concurrent = it; error = null },
                    label = concurrencyLabel,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                CouiLineField(
                    value = timeout, onValueChange = { timeout = it; error = null },
                    label = timeoutLabel,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = {
                    val c = concurrent.trim().toIntOrNull()
                    val t = timeout.trim().toIntOrNull()
                    val urlProblem = if (row.key != null) SettingsBehavior.validate(row, url) else null
                    if (url.isBlank() || c == null || c !in 1..499 || t == null || t < 0) {
                        error = invalid
                    } else if (urlProblem != null) {
                        error = urlProblem
                    } else {
                        onSave(url.trim(), c, t); onDismiss()
                    }
                },
            ),
        )
    }
}

/**
 * A [SettingRow] rendered against an arbitrary [PreferenceDataStore]: the routing-rule editor shares the protocol
 * editor's cache store semantics without going through the configuration store. Additive to [SettingRowView]; the
 * switch writes the store itself unless the caller handles it.
 */
@Composable
internal fun StoreSettingRow(
    row: SettingRow,
    store: PreferenceDataStore,
    revision: Long,
    enabled: Boolean = true,
    summaryOverride: String? = null,
    onClick: (() -> Unit)? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
) {
    val key = row.key ?: return
    val startAction = settingStartAction(row)
    when (row.kind) {
        SettingRow.Kind.SWITCH -> {
            val checked = remember(revision, key) { StoreValues.bool(store, key, row.defaultValue == "true") }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { value ->
                    if (onCheckedChange != null) onCheckedChange(value) else store.putBoolean(key, value)
                },
                title = row.title,
                summary = summaryOverride ?: row.summary,
                startAction = startAction,
                enabled = enabled,
            )
        }
        SettingRow.Kind.MENU -> {
            val value = summaryOverride
                ?: remember(revision, key) { StoreValues.menuSummary(store, row) }
            BasicComponent(
                title = row.title,
                summary = value,
                startAction = startAction,
                enabled = enabled,
                onClick = { onClick?.invoke() },
            )
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT, SettingRow.Kind.NUMBER -> {
            val value = summaryOverride
                ?: remember(revision, key) { StoreValues.text(store, key, row.defaultValue) }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                startAction = startAction,
                enabled = enabled,
                onClick = { onClick?.invoke() },
            )
        }
        SettingRow.Kind.ACTION -> {
            ArrowPreference(
                title = row.title,
                summary = summaryOverride ?: row.summary,
                startAction = startAction,
                enabled = enabled,
                onClick = { onClick?.invoke() },
            )
        }
        else -> BasicComponent(
            title = row.title,
            summary = summaryOverride ?: row.summary,
            startAction = startAction,
            enabled = enabled,
        )
    }
}

/**
 * A text editor for a store-backed row, starting from [initial] (lists stay newline-separated). Pass [multiline] for
 * newline-separated list values: the single-line field would hide every line but the last.
 */
@Composable
internal fun CouiTextInputDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    summary: String? = null,
    multiline: Boolean = false,
) {
    var value by remember { mutableStateOf(initial) }
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    if (multiline) {
        SettingDialog(
            title = title,
            summary = summary,
            error = null,
            onDismissRequest = onDismiss,
            customContent = {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    CouiMultilineField(value = value, onValueChange = { value = it }, label = title)
                }
            },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
                positive = DialogButtonBarAction(
                    text = ok, recommended = true,
                    onClick = { onSave(value); onDismiss() },
                ),
            )
        }
    } else {
        val blur = panelBlur(MaterialBlurDefaults::dialog)
        OverlayInputDialog(
            show = true,
            value = value,
            onValueChange = { value = it },
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
            materialStroke = blur != null,
            title = title,
            summary = summary,
            label = title,
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = { onSave(value); onDismiss() },
            ),
            onDismissRequest = onDismiss,
        )
    }
}

private val SYSTEM_STATUS_KEYS = setOf("batteryOptimization", "backgroundRestrictions", "notificationPermission")

/**
 * Live summary for the background/permission action rows. [refreshKey] is bumped when the page resumes,
 * because the user changes these in system settings while the app is in the background.
 */
@Composable
internal fun settingStatusSummary(key: String?, refreshKey: Int): String? {
    if (key !in SYSTEM_STATUS_KEYS) return null
    val context = LocalContext.current
    val status = remember(key, refreshKey) {
        when (key) {
            "batteryOptimization" -> BatteryOptimizations.state(context).name
            "backgroundRestrictions" -> BatteryOptimizations.isBackgroundRestricted(context).toString()
            "notificationPermission" -> NotificationManagerCompat.from(context).areNotificationsEnabled().toString()
            else -> null
        }
    }
    return when (key) {
        "batteryOptimization" -> when (status) {
            BatteryOptimizations.State.UNRESTRICTED.name -> stringResource(R.string.battery_state_unrestricted)
            BatteryOptimizations.State.RESTRICTED.name -> stringResource(R.string.battery_state_restricted)
            else -> stringResource(R.string.battery_state_optimized)
        }
        "backgroundRestrictions" ->
            // The row opens the OEM auto-start/background page, which Android has no API to query. Only surface
            // the Android "Restricted" state when it is actually set; otherwise keep the XML OEM explanation.
            if (status == "true") stringResource(R.string.battery_state_restricted)
            else null
        "notificationPermission" ->
            if (status == "true") stringResource(R.string.notification_state_enabled)
            else stringResource(R.string.notification_state_disabled)
        else -> null
    }
}
