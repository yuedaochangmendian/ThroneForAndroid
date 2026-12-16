package io.nekohasekai.sagernet.coui

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Copy
import io.github.suqi8.coui.kmp.icon.extended.Paste
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.route.RouteRule
import io.nekohasekai.sagernet.ui.PackageNameInput
import io.nekohasekai.sagernet.utils.PackageCache

/**
 * Apps VPN mode in COUI: the allow/bypass mode switch, a searchable checkbox list of installed apps, and the
 * clipboard import/export plus auto-select actions. Writes the same [DataStore] keys the View screen used.
 */
@Composable
fun PerAppPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showSystem by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var revisions by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf(parseSelected()) }
    var bypass by remember { mutableStateOf(DataStore.bypass) }
    var confirmClear by remember { mutableStateOf(false) }
    var addNames by remember { mutableStateOf(false) }
    var autoSelect by remember { mutableStateOf(false) }

    val apps = remember(showSystem, query, revisions) {
        val snapshot = PackageCache.snapshot()
        snapshot.installedPackages.values
            .filter { it.packageName != BuildConfig.APPLICATION_ID }
            .mapNotNull { info -> info.applicationInfo?.let { info to it } }
            .filter { (_, appInfo) -> showSystem || appInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
            .filter { (info, _) ->
                query.isBlank() || snapshot.loadLabel(info.packageName).contains(query, ignoreCase = true) ||
                    info.packageName.contains(query, ignoreCase = true)
            }
            .sortedBy { (info, _) -> snapshot.loadLabel(info.packageName).lowercase() }
    }
    val snapshot = remember(revisions) { PackageCache.snapshot() }

    fun save(next: Set<String>) {
        selected = next
        DataStore.individual = next.distinct().sorted().joinToString("\n")
        DataStore.proxyApps = true
        revisions++
    }

    CouiPage(
        title = stringResource(R.string.proxied_apps),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        actions = {
            // Clipboard import / export as the same circular icon buttons the editors' top bars use.
            CouiCircleAction(
                icon = COUIIcons.Paste,
                contentDescription = stringResource(R.string.action_import),
                onClick = {
                    val text = SagerNet.getClipboardText()
                    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                    if (lines.isEmpty()) return@CouiCircleAction
                    val mode = lines.firstOrNull()?.toBooleanStrictOrNull()
                    val names = (if (mode == null) lines else lines.drop(1))
                        .filter { it != RouteRule.UNKNOWN_PACKAGE && PackageNameInput.isPackageName(it) }
                    if (mode != null) {
                        bypass = mode
                        DataStore.bypass = mode
                    }
                    save(names.toSet())
                },
            )
            CouiCircleAction(
                icon = COUIIcons.Copy,
                contentDescription = stringResource(R.string.action_export_clipboard),
                onClick = {
                    SagerNet.trySetPrimaryClip("$bypass\n${DataStore.individual}")
                },
            )
        },
        overlays = {
            if (confirmClear) {
                CouiConfirmDialog(
                    show = true, title = stringResource(R.string.delete),
                    summary = stringResource(R.string.confirm_clear),
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = { save(emptySet()); confirmClear = false },
                    onDismiss = { confirmClear = false },
                )
            }
            if (addNames) {
                SettingTextDialog(
                    row = SettingRow(
                        key = null, kind = SettingRow.Kind.TEXT,
                        title = stringResource(R.string.picker_add_package),
                        summary = stringResource(R.string.picker_add_package),
                    ),
                    onDismiss = { addNames = false },
                    onSave = { text ->
                        val names = text.split(Regex("[\\s,]+")).filter { PackageNameInput.isPackageName(it) }
                        save(selected + names); addNames = false
                    },
                )
            }
            if (autoSelect) {
                CouiConfirmDialog(
                    show = true, title = stringResource(R.string.auto_select_proxy_apps),
                    summary = stringResource(R.string.auto_select_proxy_apps_message),
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = {
                        val preset = runCatching {
                            context.assets.open("proxy_packagename.txt").bufferedReader().useLines { lines ->
                                lines.map { it.trim() }.filter { it.isNotEmpty() && PackageNameInput.isPackageName(it) }.toSet()
                            }
                        }.getOrDefault(emptySet())
                        // Preset lists apps that need proxying; in bypass mode select everything else.
                        val installed = snapshot.installedPackages.keys.filter { it != BuildConfig.APPLICATION_ID }.toSet()
                        save(if (bypass) installed - preset + "android" else preset)
                        autoSelect = false
                    },
                    onDismiss = { autoSelect = false },
                )
            }
        },
    ) {
        item(key = "mode") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "enabled") {
                        SwitchPreference(
                            checked = DataStore.proxyApps,
                            onCheckedChange = { enabled ->
                                DataStore.proxyApps = enabled
                                revisions++
                                if (!enabled) onBack()
                            },
                            title = stringResource(R.string.proxied_apps),
                            summary = stringResource(R.string.proxied_apps_summary),
                        )
                    }
                    item(key = "bypass") {
                        SwitchPreference(
                            checked = bypass,
                            onCheckedChange = {
                                bypass = it
                                DataStore.bypass = it
                                revisions++
                            },
                            title = stringResource(R.string.bypass_apps),
                            summary = stringResource(R.string.bypass_apps),
                            enabled = DataStore.proxyApps,
                        )
                    }
                }
            }
        }
        item(key = "cat-actions") { PreferenceCategory(title = stringResource(R.string.menu_tools)) }
        item(key = "actions") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "show-system") {
                        SwitchPreference(
                            checked = showSystem, onCheckedChange = { showSystem = it },
                            title = stringResource(R.string.show_system_apps),
                        )
                    }
                    item(key = "add") {
                        io.github.suqi8.coui.kmp.basic.BasicComponent(
                            title = stringResource(R.string.picker_add_package),
                            onClick = { addNames = true },
                        )
                    }
                    item(key = "auto") {
                        io.github.suqi8.coui.kmp.basic.BasicComponent(
                            title = stringResource(R.string.auto_select_proxy_apps),
                            onClick = { autoSelect = true },
                        )
                    }
                    item(key = "clear") {
                        io.github.suqi8.coui.kmp.basic.BasicComponent(
                            title = stringResource(R.string.delete),
                            onClick = { confirmClear = true },
                        )
                    }
                }
            }
        }
        item(key = "cat-search") { PreferenceCategory(title = stringResource(R.string.search_apps)) }
        item(key = "search") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                androidx.compose.foundation.layout.Box(Modifier.padding(12.dp)) {
                    io.github.suqi8.coui.kmp.basic.TextField(
                        value = query,
                        onValueChange = { query = it },
                        label = stringResource(R.string.search_apps),
                        singleLine = true,
                    )
                }
            }
        }
        item(key = "cat-apps") { PreferenceCategory(title = stringResource(R.string.apps, apps.size)) }
        items(apps, key = { (info, _) -> info.packageName }) { (info, appInfo) ->
            val name = snapshot.loadLabel(info.packageName)
            val system = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) {
                CardListGroup {
                    item(key = "app-${info.packageName}") {
                        CheckboxPreference(
                            title = name,
                            summary = if (system) info.packageName else null,
                            checked = info.packageName in selected,
                            onCheckedChange = { checked ->
                                val next = selected.toMutableSet()
                                if (checked) next += info.packageName else next -= info.packageName
                                save(next)
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun parseSelected(): Set<String> =
    DataStore.individual.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
