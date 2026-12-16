package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceDataStore
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.InputPreference
import io.github.suqi8.coui.kmp.preference.ListPreferenceEntry
import io.github.suqi8.coui.kmp.preference.MultiSelectListPreference
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.outbound.json.JsonInput

@Composable
internal fun settingDisabled(row: SettingRow): Boolean {
    val dependency = row.dependency ?: return false
    return !SettingValues.boolValue(dependency, false)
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
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = label,
        singleLine = false,
        minLines = minLines,
        maxLines = maxLines,
    )
}

/** Text/number editor with the registry's validator applied before commit. */
@Composable
internal fun SettingTextDialog(
    row: SettingRow,
    numeric: Boolean = false,
    multiline: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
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
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val invalid = stringResource(R.string.invalid_value, value)
    val keyboard = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = row.title,
        summary = error ?: row.dialogMessage ?: row.summary,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (multiline) {
                    CouiMultilineField(value = value, onValueChange = { value = it; error = null }, label = row.title)
                } else {
                    InputPreference(
                        value = value,
                        onValueChange = { value = it; error = null },
                        title = row.title,
                        keyboardOptions = keyboard,
                    )
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = {
                    val text = value.trim()
                    val key = row.key
                    if (VirtualSettings.handles(key)) {
                        // Validate only; the caller's onSave performs the single write.
                        if (VirtualSettings.accepts(key!!, text)) onSave(text) else error = invalid
                    } else {
                        val setting = SettingsRegistry.find(key.orEmpty())
                        if (numeric && setting != null && !setting.accepts(text)) {
                            error = invalid
                        } else {
                            onSave(text)
                        }
                    }
                },
            ),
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
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val hint = stringResource(R.string.dns_server_list_race)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = row.title,
        summary = row.dialogMessage ?: row.summary,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CouiMultilineField(value = value, onValueChange = { value = it }, label = row.title)
                io.github.suqi8.coui.kmp.basic.Text(
                    text = hint,
                    style = io.github.suqi8.coui.kmp.theme.COUITheme.textStyles.caption,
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
                    val servers = value.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                    onSave(servers.distinct().joinToString(",")); onDismiss()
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
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val invalid = stringResource(R.string.raw_json_invalid)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = row.title,
        summary = error ?: row.dialogMessage ?: row.summary,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CouiMultilineField(
                    value = value,
                    onValueChange = { value = it; error = null },
                    label = row.title,
                    minLines = 4,
                    maxLines = 10,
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
                    val valid = text.isEmpty() || JsonInput.parseValue(text) != null
                    if (valid) onSave(text) else error = invalid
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
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val invalid = stringResource(R.string.invalid_value, "")
    val concurrencyLabel = stringResource(R.string.test_concurrency)
    val timeoutLabel = stringResource(R.string.connection_test_timeout)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = row.title,
        summary = error ?: row.dialogMessage ?: row.summary,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 16.dp)) {
                InputPreference(value = url, onValueChange = { url = it; error = null }, title = row.title)
                InputPreference(
                    value = concurrent, onValueChange = { concurrent = it; error = null },
                    title = concurrencyLabel,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                InputPreference(
                    value = timeout, onValueChange = { timeout = it; error = null },
                    title = timeoutLabel,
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
                    if (url.isBlank() || c == null || c !in 1..499 || t == null || t < 0) {
                        error = invalid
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
                enabled = enabled,
            )
        }
        SettingRow.Kind.MENU -> {
            val value = summaryOverride
                ?: remember(revision, key) { StoreValues.menuSummary(store, row) }
            BasicComponent(title = row.title, summary = value, enabled = enabled, onClick = { onClick?.invoke() })
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT, SettingRow.Kind.NUMBER -> {
            val value = summaryOverride
                ?: remember(revision, key) { StoreValues.text(store, key, row.defaultValue) }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                enabled = enabled,
                onClick = { onClick?.invoke() },
            )
        }
        SettingRow.Kind.ACTION -> {
            ArrowPreference(
                title = row.title,
                summary = summaryOverride ?: row.summary,
                enabled = enabled,
                onClick = { onClick?.invoke() },
            )
        }
        else -> BasicComponent(title = row.title, summary = summaryOverride ?: row.summary, enabled = enabled)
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
    summary: String? = null,
    multiline: Boolean = false,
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
        summary = summary,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (multiline) {
                    CouiMultilineField(value = value, onValueChange = { value = it }, label = title)
                } else {
                    InputPreference(value = value, onValueChange = { value = it }, title = title)
                }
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
}
