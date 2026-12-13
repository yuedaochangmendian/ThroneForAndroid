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
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.InputPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference

/**
 * A settings sub-screen rendered from its upstream preference XML: every row keeps its key, title, summary,
 * entries and default, bound to the configuration store. Action rows (always-on VPN, battery, background
 * restrictions, the JSON editors, the WARP entry) dispatch to the same handlers the View screens used.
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
            val row = textEdit
            if (row != null) {
                TextEditDialog(
                    row = row,
                    onDismiss = { textEdit = null },
                    onSave = { value ->
                        row.key?.let { key ->
                            if (row.kind == SettingRow.Kind.LIST_TEXT) SettingValues.setListText(key, value)
                            else SettingValues.setRaw(key, value)
                        }
                        textEdit = null
                    },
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
                                SettingRowView(row, revision, onAction = { onAction(row) }, onEdit = { textEdit = row }, onMenu = { menuPick = row })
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
    onAction: () -> Unit,
    onEdit: () -> Unit,
    onMenu: () -> Unit,
) {
    val context = LocalContext.current
    when (row.kind) {
        SettingRow.Kind.SWITCH -> {
            val default = row.defaultValue == "true"
            val checked = remember(revision, row.key) { SettingValues.boolValue(row.key ?: "", default) }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { row.key?.let { key -> SettingValues.setBool(key, it) } },
                title = row.title,
                summary = row.summary,
            )
        }
        SettingRow.Kind.MENU -> {
            val value = remember(revision, row.key) { SettingValues.menuSummary(row) }
            BasicComponent(
                title = row.title,
                summary = value ?: row.summary,
                onClick = onMenu,
            )
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT, SettingRow.Kind.DNS_SERVER -> {
            val value = remember(revision, row.key) {
                if (row.kind == SettingRow.Kind.LIST_TEXT) SettingValues.listTextValue(row)
                else SettingValues.textValue(row)
            }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                onClick = onEdit,
            )
        }
        SettingRow.Kind.MULTI -> {
            val selected = remember(revision, row.key) {
                (DataStore.configurationStore.getStringSet(row.key ?: "", mutableSetOf()) ?: mutableSetOf()).toSet()
            }
            val summary = row.entries.filterIndexed { i, _ ->
                row.entryValues.getOrNull(i) in selected
            }.joinToString(", ")
            BasicComponent(title = row.title, summary = summary.ifEmpty { row.summary ?: "" }, onClick = onEdit)
        }
        SettingRow.Kind.JSON -> {
            BasicComponent(title = row.title, summary = row.summary, onClick = onAction)
        }
        SettingRow.Kind.ACTION -> {
            ArrowPreference(title = row.title, summary = row.summary, onClick = onAction)
        }
        SettingRow.Kind.CATEGORY -> { /* headers are sections */ }
    }
}

/** The text / list-text editor dialog (the EditTextPreference's dialog, COUI-styled). */
@Composable
private fun TextEditDialog(
    row: SettingRow,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(row.key) {
        mutableStateOf(
            if (row.kind == SettingRow.Kind.LIST_TEXT) SettingValues.listTextValue(row)
            else SettingValues.textValue(row)
        )
    }
    val blur = panelBlur(io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults::dialog)
    io.github.suqi8.coui.kmp.overlay.OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: io.github.suqi8.coui.kmp.layout.DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = row.title,
        summary = row.dialogMessage ?: row.summary,
        onDismissRequest = onDismiss,
        customContent = {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                InputPreference(
                    value = value,
                    onValueChange = { value = it },
                    title = row.title,
                )
            }
        },
    ) {
        io.github.suqi8.coui.kmp.layout.DialogButtonBar(
            negative = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction(
                text = stringResource(android.R.string.cancel), onClick = onDismiss,
            ),
            positive = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction(
                text = stringResource(android.R.string.ok), recommended = true, onClick = { onSave(value) },
            ),
        )
    }
}
