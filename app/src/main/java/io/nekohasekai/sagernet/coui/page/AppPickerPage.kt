@file:OptIn(ExperimentalScrollBarApi::class)

package io.nekohasekai.sagernet.coui.page

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.coui.ui.CouiPageScaffold
import io.nekohasekai.sagernet.coui.ui.couiPageScroll
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.route.RouteRule
import io.nekohasekai.sagernet.utils.PackageCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The routing-rule app picker: a searchable multi-select list of installed apps plus the "unknown apps" entry, the
 * same choice [io.nekohasekai.sagernet.ui.AppListActivity] offers. Returns the package names in selection order;
 * the rule editor stores them under `package_name` through its cache-store binding.
 */
private class AppPickerEntry(
    val packageName: String,
    val label: String,
    val system: Boolean,
    val unknown: Boolean = false,
)

@Composable
fun AppPickerPage(
    selected: List<String>,
    onBack: () -> Unit,
    onDone: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var loaded by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<AppPickerEntry>>(emptyList()) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        val next = query.trim()
        if (next.isEmpty()) {
            appliedQuery = ""
            return@LaunchedEffect
        }
        delay(120)
        appliedQuery = next
    }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(selected.distinct().toCollection(LinkedHashSet())) }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val contentListState = rememberLazyListState()
    val resultsListState = rememberLazyListState()
    // Hide the IME when either list starts scrolling.
    LaunchedEffect(resultsListState) {
        snapshotFlow { resultsListState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) focusManager.clearFocus()
        }
    }
    LaunchedEffect(contentListState) {
        snapshotFlow { contentListState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) focusManager.clearFocus()
        }
    }

    LaunchedEffect(Unit) {
        val entries = withContext(Dispatchers.IO) {
            PackageCache.awaitLoadSync()
            val snapshot = PackageCache.snapshot()
            val list = snapshot.installedPackages.values
                .filter { it.packageName != BuildConfig.APPLICATION_ID }
                .mapNotNull { info ->
                    info.applicationInfo?.let { app ->
                        AppPickerEntry(
                            packageName = info.packageName,
                            label = app.loadLabel(context.packageManager).toString(),
                            system = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        )
                    }
                }
                .toMutableList()
            list.add(
                0,
                AppPickerEntry(
                    RouteRule.UNKNOWN_PACKAGE,
                    context.getString(R.string.route_rule_unknown_apps),
                    system = false,
                    unknown = true,
                ),
            )
            // A selected package that is not installed stays listed, so it survives a round trip.
            for (name in selected) {
                if (name == RouteRule.UNKNOWN_PACKAGE || list.any { it.packageName == name }) continue
                list.add(AppPickerEntry(name, name, system = false))
            }
            list.sortedWith(compareBy({ !it.unknown }, { it.label.lowercase() }))
        }
        apps = entries
        loaded = true
    }

    val available = remember(apps, showSystem, chosen) {
        apps.filter { entry -> entry.unknown || showSystem || !entry.system || entry.packageName in chosen }
    }
    val visible by remember(available) {
        derivedStateOf {
            if (appliedQuery.isBlank()) {
                available
            } else {
                available.filter { entry ->
                    entry.unknown ||
                        entry.label.contains(appliedQuery, ignoreCase = true) ||
                        entry.packageName.contains(appliedQuery, ignoreCase = true)
                }
            }
        }
    }

    fun togglePackage(packageName: String, checked: Boolean) {
        val next = LinkedHashSet(chosen)
        if (checked) next.add(packageName) else next.remove(packageName)
        chosen = next
    }

    CouiPageScaffold(
        title = stringResource(R.string.select_apps),
        modifier = modifier,
        subtitle = stringResource(R.string.picker_selected, chosen.size),
        onBack = {
            focusManager.clearFocus()
            onBack()
        },
        wide = isWideWindow(),
        actions = {
            TextButton(
                text = stringResource(android.R.string.ok),
                onClick = {
                    focusManager.clearFocus()
                    onDone(chosen.toList())
                },
            )
        },
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = {
                    searching = it
                    if (!it) {
                        query = ""
                        focusManager.clearFocus()
                    }
                },
                cancelText = stringResource(android.R.string.cancel),
                label = stringResource(R.string.search_apps),
            )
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
                    item(key = "system") {
                        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                            CardListGroup {
                                item(key = "show-system") {
                                    SwitchPreference(
                                        checked = showSystem,
                                        onCheckedChange = { showSystem = it },
                                        title = stringResource(R.string.show_system_apps),
                                    )
                                }
                            }
                        }
                    }
                    item(key = "cat-apps") {
                        PreferenceCategory(title = stringResource(R.string.apps, available.size))
                    }
                    if (!loaded) {
                        item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
                    }
                    items(available, key = { it.packageName }) { entry ->
                        AppPickerAppCard(
                            entry = entry,
                            checked = entry.packageName in chosen,
                            onCheckedChange = { checked ->
                                focusManager.clearFocus()
                                togglePackage(entry.packageName, checked)
                            },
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
                    when {
                        !loaded -> {
                            item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
                        }
                        visible.isEmpty() && query.isNotBlank() -> {
                            item(key = "no-results") { EmptyState(title = stringResource(R.string.coui_no_results)) }
                        }
                        else -> {
                            item(key = "cat-apps") {
                                PreferenceCategory(title = stringResource(R.string.apps, visible.size))
                            }
                            items(visible, key = { it.packageName }) { entry ->
                                AppPickerAppCard(
                                    entry = entry,
                                    checked = entry.packageName in chosen,
                                    onCheckedChange = { checked ->
                                        focusManager.clearFocus()
                                        togglePackage(entry.packageName, checked)
                                    },
                                )
                            }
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
private fun AppPickerAppCard(
    entry: AppPickerEntry,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        CardListGroup {
            item(key = "app-${entry.packageName}") {
                CheckboxPreference(
                    title = entry.label,
                    summary = when {
                        entry.unknown -> stringResource(R.string.route_rule_unknown_apps_desc)
                        entry.system -> entry.packageName
                        entry.label == entry.packageName -> null
                        else -> entry.packageName
                    },
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    }
}
