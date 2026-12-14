package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore

/**
 * A settings sub-screen rendered from its upstream preference XML: every row keeps its key, title, summary,
 * entries and default, bound to the configuration store through the [SettingValues] registry. Action rows
 * (always-on VPN, battery, background restrictions, the JSON editors, the WARP entry) dispatch to the same
 * handlers the View screens used.
 */
@Composable
fun XmlSettingsPage(
    title: String,
    xmlRes: Int,
    onBack: () -> Unit,
    onAction: (SettingRow) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    SettingsRevision.install()
    val revision by SettingsRevision.version.collectAsStateWithLifecycle()
    val sections = remember(xmlRes) { SettingsXml.parse(context, xmlRes) }
    var textEdit by remember { mutableStateOf<SettingRow?>(null) }
    var menuPick by remember { mutableStateOf<SettingRow?>(null) }
    var dnsEdit by remember { mutableStateOf<SettingRow?>(null) }
    var jsonEdit by remember { mutableStateOf<SettingRow?>(null) }
    var urlTestEdit by remember { mutableStateOf<SettingRow?>(null) }
    var colorEdit by remember { mutableStateOf<SettingRow?>(null) }

    CouiPage(
        title = title,
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        overlays = {
            val menu = menuPick
            if (menu != null) {
                val values = menu.entryValues.ifEmpty { menu.entries }
                CouiChoiceDialog(
                    show = true,
                    title = menu.title,
                    items = menu.entries.ifEmpty { values },
                    onPick = { i ->
                        menu.key?.let { key -> values.getOrNull(i)?.let { SettingValues.setRaw(key, it) } }
                        menuPick = null
                    },
                    onDismiss = { menuPick = null },
                )
            }
            val text = textEdit
            if (text != null) {
                SettingTextDialog(
                    row = text,
                    numeric = text.kind == SettingRow.Kind.NUMBER || VirtualSettings.handles(text.key),
                    multiline = text.kind == SettingRow.Kind.LIST_TEXT,
                    onDismiss = { textEdit = null },
                    onSave = { value ->
                        val key = text.key
                        if (key != null) {
                            when {
                                VirtualSettings.handles(key) -> VirtualSettings.setText(key, value)
                                // A list row lives as a JSON array in the store: writing it as a plain string would
                                // never be read back by the getStringList consumers.
                                text.kind == SettingRow.Kind.LIST_TEXT -> SettingValues.setListText(key, value)
                                else -> SettingValues.setRaw(key, value)
                            }
                        }
                        textEdit = null
                    },
                )
            }
            val dns = dnsEdit
            if (dns != null) {
                SettingDnsDialog(
                    row = dns,
                    onDismiss = { dnsEdit = null },
                    onSave = { value -> dns.key?.let { SettingValues.setRaw(it, value) }; dnsEdit = null },
                )
            }
            val json = jsonEdit
            if (json != null) {
                SettingJsonDialog(
                    row = json,
                    onDismiss = { jsonEdit = null },
                    onSave = { value -> json.key?.let { SettingValues.setRaw(it, value) }; jsonEdit = null },
                )
            }
            val url = urlTestEdit
            if (url != null) {
                SettingUrlTestDialog(
                    row = url,
                    onDismiss = { urlTestEdit = null },
                    onSave = { value, concurrent, timeout ->
                        url.key?.let { SettingValues.setRaw(it, value) }
                        DataStore.testConcurrent = concurrent
                        DataStore.urlTestTimeoutMs = timeout
                        urlTestEdit = null
                    },
                )
            }
            val color = colorEdit
            if (color != null) {
                CouiConfirmDialog(
                    show = true, title = color.title,
                    summary = stringResource(R.string.theme),
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = { colorEdit = null }, onDismiss = { colorEdit = null },
                )
            }
        },
    ) {
        sections.forEachIndexed { sectionIndex, section ->
            if (section.title != null) {
                item(key = "cat-$sectionIndex") { PreferenceCategory(title = section.title) }
            }
            item(key = "card-$sectionIndex") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        section.rows.forEachIndexed { rowIndex, row ->
                            item(key = "r-$sectionIndex-$rowIndex-${row.key}") {
                                SettingRowView(
                                    row = row,
                                    revision = revision,
                                    disabled = settingDisabled(row),
                                    onAction = { onAction(row) },
                                    onEdit = { textEdit = row },
                                    onMenu = { menuPick = row },
                                    onDns = { dnsEdit = row },
                                    onJson = { jsonEdit = row },
                                    onUrlTest = { urlTestEdit = row },
                                    onColor = { colorEdit = row },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRowView(
    row: SettingRow,
    revision: Long,
    disabled: Boolean,
    onAction: () -> Unit,
    onEdit: () -> Unit,
    onMenu: () -> Unit,
    onDns: () -> Unit,
    onJson: () -> Unit,
    onUrlTest: () -> Unit,
    onColor: () -> Unit,
) {
    when (row.kind) {
        SettingRow.Kind.SWITCH -> {
            val default = row.defaultValue == "true"
            val virtual = VirtualSettings.handles(row.key)
            val checked = remember(revision, row.key) {
                if (virtual) VirtualSettings.bool(row.key!!) else SettingValues.boolValue(row.key ?: "", default)
            }
            // Apps VPN mode is a page, not a bare toggle: the View switch opened the app list, which owns the
            // on/off and mode controls. Rendering it as a switch here left the per-app page unreachable.
            if (row.key in SWITCH_OPENS_PAGE) {
                ArrowPreference(
                    title = row.title,
                    summary = row.summary,
                    enabled = !disabled,
                    onClick = onAction,
                )
                return
            }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { on ->
                    row.key?.let { key ->
                        if (virtual) VirtualSettings.setBool(key, on) else SettingValues.setBool(key, on)
                    }
                },
                title = row.title,
                summary = row.summary,
                enabled = !disabled,
            )
        }
        SettingRow.Kind.MENU -> {
            val value = remember(revision, row.key) { SettingValues.menuSummary(row) }
            BasicComponent(
                title = row.title,
                summary = value ?: row.summary,
                enabled = !disabled,
                onClick = onMenu,
            )
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT, SettingRow.Kind.NUMBER -> {
            val virtual = VirtualSettings.handles(row.key)
            val value = remember(revision, row.key) {
                when {
                    virtual -> VirtualSettings.text(row.key!!)
                    row.kind == SettingRow.Kind.LIST_TEXT -> SettingValues.listTextValue(row)
                    else -> SettingValues.textValue(row)
                }
            }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                enabled = !disabled && (!virtual || VirtualSettings.enabled(row.key!!)),
                onClick = onEdit,
            )
        }
        SettingRow.Kind.URL_TEST -> {
            val value = remember(revision, row.key) { SettingValues.textValue(row) }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                enabled = !disabled,
                onClick = onUrlTest,
            )
        }
        SettingRow.Kind.DNS_SERVER -> {
            val value = remember(revision, row.key) { SettingValues.textValue(row) }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                enabled = !disabled,
                onClick = onDns,
            )
        }
        SettingRow.Kind.MULTI -> SettingMultiRow(row = row, enabled = !disabled, revision = revision)
        SettingRow.Kind.JSON -> {
            val value = remember(revision, row.key) { SettingValues.textValue(row) }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                enabled = !disabled,
                onClick = onJson,
            )
        }
        SettingRow.Kind.COLOR -> {
            val hex = remember(revision, row.key) { SettingValues.textValue(row) }
            BasicComponent(
                title = row.title,
                summary = hex.ifEmpty { row.summary ?: "" },
                enabled = !disabled,
                onClick = onColor,
            )
        }
        SettingRow.Kind.ACTION -> {
            ArrowPreference(title = row.title, summary = row.summary, enabled = !disabled, onClick = onAction)
        }
        SettingRow.Kind.CATEGORY -> { /* headers are sections */ }
    }
}

/** Switch rows that also navigate when turned on, as the View screens did. */
private val SWITCH_OPENS_PAGE = setOf("proxyApps")
