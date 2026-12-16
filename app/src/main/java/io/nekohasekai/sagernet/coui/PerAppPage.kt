@file:OptIn(ExperimentalScrollBarApi::class)

package io.nekohasekai.sagernet.coui

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Copy
import io.github.suqi8.coui.kmp.icon.extended.Paste
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.route.RouteRule
import io.nekohasekai.sagernet.ui.PackageNameInput
import io.nekohasekai.sagernet.utils.PackageCache

/** One installed app row of the per-app screen. */
private class PerAppEntry(
    val packageName: String,
    val label: String,
    val system: Boolean,
)

/**
 * Apps VPN mode in COUI: the allow/bypass mode switch, a searchable checkbox list of installed apps, and the
 * clipboard import/export plus auto-select actions. Writes the same [DataStore] keys the View screen used.
 */
@Composable
fun PerAppPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showSystem by remember { mutableStateOf(true) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var revisions by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf(parseSelected()) }
    var bypass by remember { mutableStateOf(DataStore.bypass) }
    var confirmClear by remember { mutableStateOf(false) }
    var addNames by remember { mutableStateOf(false) }
    var autoSelect by remember { mutableStateOf(false) }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val contentListState = rememberLazyListState()
    val resultsListState = rememberLazyListState()

    val snapshot = remember(revisions) { PackageCache.snapshot() }
    val apps = remember(snapshot, showSystem) {
        snapshot.installedPackages.values
            .filter { it.packageName != BuildConfig.APPLICATION_ID }
            .mapNotNull { info ->
                info.applicationInfo?.let { appInfo ->
                    PerAppEntry(
                        packageName = info.packageName,
                        label = snapshot.loadLabel(info.packageName),
                        system = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    )
                }
            }
            .filter { showSystem || !it.system }
            .sortedBy { it.label.lowercase() }
    }
    val visible = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter { entry ->
            entry.label.contains(query, ignoreCase = true) ||
                entry.packageName.contains(query, ignoreCase = true)
        }
    }

    fun save(next: Set<String>) {
        selected = next
        DataStore.individual = next.distinct().sorted().joinToString("\n")
        DataStore.proxyApps = true
        revisions++
    }

    fun togglePackage(packageName: String, checked: Boolean) {
        val next = selected.toMutableSet()
        if (checked) next += packageName else next -= packageName
        save(next)
    }

    CouiPageScaffold(
        title = stringResource(R.string.proxied_apps),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        topBarSearchState = searchState,
        actions = {
            // Clipboard import / export as the same circular icon buttons the editors' top bars use.
            CouiCircleAction(
                icon = COUIIcons.Paste,
                contentDescription = stringResource(R.string.action_import),
                onClick = {
                    val text = SagerNet.getClipboardText()
                    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                    if (lines.isEmpty()) return@CouiCircleAction
                    val mode = lines.first().toBooleanStrictOrNull()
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
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { searching = it; if (!it) query = "" },
                cancelText = stringResource(android.R.string.cancel),
                label = stringResource(R.string.search_apps),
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
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                LazyColumn(
                    state = contentListState,
                    modifier = Modifier.couiPageScroll(scope).topAppBarSearchContent(searchState),
                    contentPadding = scope.contentPadding,
                    flingBehavior = rememberCOUIFlingBehavior(),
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
                                    BasicComponent(
                                        title = stringResource(R.string.picker_add_package),
                                        onClick = { addNames = true },
                                    )
                                }
                                item(key = "auto") {
                                    BasicComponent(
                                        title = stringResource(R.string.auto_select_proxy_apps),
                                        onClick = { autoSelect = true },
                                    )
                                }
                                item(key = "clear") {
                                    BasicComponent(
                                        title = stringResource(R.string.delete),
                                        onClick = { confirmClear = true },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "cat-apps") {
                        PreferenceCategory(title = stringResource(R.string.apps, apps.size))
                    }
                    items(apps, key = { it.packageName }) { entry ->
                        PerAppAppCard(
                            entry = entry,
                            checked = entry.packageName in selected,
                            onCheckedChange = { checked -> togglePackage(entry.packageName, checked) },
                        )
                    }
                    item(key = "tail") { Spacer(Modifier.height(32.dp)) }
                }
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(contentListState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    trackPadding = scope.contentPadding,
                )
            }
            if (searchState.isResultsVisible) {
                LazyColumn(
                    state = resultsListState,
                    modifier = Modifier.couiPageScroll(scope).topAppBarSearchResults(searchState),
                    contentPadding = scope.contentPadding,
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (visible.isEmpty() && query.isNotBlank()) {
                        item(key = "no-results") { EmptyState(title = stringResource(R.string.coui_no_results)) }
                    } else {
                        item(key = "cat-apps") {
                            PreferenceCategory(title = stringResource(R.string.apps, visible.size))
                        }
                        items(visible, key = { it.packageName }) { entry ->
                            PerAppAppCard(
                                entry = entry,
                                checked = entry.packageName in selected,
                                onCheckedChange = { checked -> togglePackage(entry.packageName, checked) },
                            )
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(32.dp)) }
                }
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(resultsListState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    trackPadding = scope.contentPadding,
                )
            }
        }
    }
}

@Composable
private fun PerAppAppCard(
    entry: PerAppEntry,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        CardListGroup {
            item(key = "app-${entry.packageName}") {
                CheckboxPreference(
                    title = entry.label,
                    summary = if (entry.system) entry.packageName else null,
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    }
}

private fun parseSelected(): Set<String> =
    DataStore.individual.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
