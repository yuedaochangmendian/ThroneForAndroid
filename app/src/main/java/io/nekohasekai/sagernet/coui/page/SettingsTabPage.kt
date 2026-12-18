@file:OptIn(ExperimentalScrollBarApi::class)

package io.nekohasekai.sagernet.coui.page

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.SearchHistory
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.ui.CouiPageScaffold
import io.nekohasekai.sagernet.coui.ui.couiPageScroll
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.SettingRowIcon
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface SettingsSearchResult {
    val label: String
    val id: String

    data class Page(override val label: String, val target: SettingsTarget) : SettingsSearchResult {
        override val id: String = "page-${target.name}"
    }

    data class Row(
        override val label: String,
        val target: SettingsTarget,
        val highlightKey: String?,
        val summary: String?,
        val iconRes: Int?,
    ) : SettingsSearchResult {
        override val id: String = "row-${target.name}-${highlightKey ?: label}"
    }

    data class Profile(override val label: String, val profile: ProxyEntity) : SettingsSearchResult {
        override val id: String = "profile-${profile.id}"
    }
}

/**
 * The 设置 tab: the settings entries in two groups — 网络 (inbound / TUN / routing / DNS / presets /
 * subscription / core) and 通用 (general / appearance / testing / backup / about / check for updates).
 * The global search over profiles and settings lives here.
 */
@Composable
fun SettingsTabPage(
    onSettings: (SettingsTarget, String?) -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    onOpenProfile: (ProxyEntity) -> Unit = {},
) {
    val dataVersion = rememberDataVersion()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var settingEntries by remember { mutableStateOf<List<SettingsSearchEntry>?>(null) }

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val contentListState = rememberLazyListState()
    val resultsListState = rememberLazyListState()
    // Hide the IME when a list starts scrolling, like the ColorOS settings search.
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
    // The official search-history panel: the last committed queries, persisted across restarts.
    val historyPrefs = remember { context.getSharedPreferences("coui_search", Context.MODE_PRIVATE) }
    var history by remember {
        mutableStateOf(historyPrefs.getString("history", "").orEmpty().split('\n').filter { it.isNotBlank() })
    }
    fun rememberQuery(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        history = (listOf(q) + history.filter { it != q }).take(12)
        historyPrefs.edit().putString("history", history.joinToString("\n")).apply()
    }

    val networkItems = listOf(
        stringResource(R.string.settings_inbound) to SettingsTarget.Inbound,
        stringResource(R.string.settings_tun) to SettingsTarget.Tun,
        stringResource(R.string.settings_routing) to SettingsTarget.Routing,
        stringResource(R.string.settings_dns) to SettingsTarget.Dns,
        stringResource(R.string.settings_presets) to SettingsTarget.Presets,
        stringResource(R.string.grp_settings_subscription) to SettingsTarget.Subscriptions,
        stringResource(R.string.settings_core) to SettingsTarget.Core,
        stringResource(R.string.root_page_title) to SettingsTarget.Root,
    )
    val generalItems = listOf(
        stringResource(R.string.settings_general) to SettingsTarget.General,
        stringResource(R.string.settings_appearance) to SettingsTarget.Appearance,
        stringResource(R.string.settings_testing) to SettingsTarget.Testing,
        stringResource(R.string.settings_backup) to SettingsTarget.Backup,
        stringResource(R.string.menu_about) to SettingsTarget.About,
        stringResource(R.string.update_check) to SettingsTarget.Update,
    )
    val allItems = networkItems + generalItems

    // Debounce the input before querying; the database scan runs on IO and an older request is cancelled by
    // LaunchedEffect when the query changes.
    var searchQuery by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            searchQuery = ""
            return@LaunchedEffect
        }
        delay(280L)
        searchQuery = trimmed
    }
    var results by remember { mutableStateOf<List<SettingsSearchResult>>(emptyList()) }
    var resultsFor by remember { mutableStateOf("") }
    var resultsLoading by remember { mutableStateOf(false) }
    LaunchedEffect(searchQuery, dataVersion, allItems) {
        if (searchQuery.isBlank()) {
            results = emptyList()
            resultsFor = ""
            resultsLoading = false
            return@LaunchedEffect
        }
        val tokens = settingsSearchTokens(searchQuery)
        if (tokens.isEmpty()) {
            results = emptyList()
            resultsFor = searchQuery
            resultsLoading = false
            return@LaunchedEffect
        }
        resultsLoading = true
        val cachedEntries = settingEntries
        val (profileResults, entries) = withContext(Dispatchers.IO) {
            val profiles = runCatching {
                SagerDatabase.proxyDao.getAll()
                    .filter { matchesSettingsSearch(tokens, normalizeSettingsSearchText(it.displayName())) }
                    .map { SettingsSearchResult.Profile(it.displayName(), it) }
            }.getOrDefault(emptyList())
            val allEntries = cachedEntries ?: buildSettingsSearchEntries(context)
            profiles to allEntries
        }
        if (cachedEntries == null) settingEntries = entries
        val pageResults = allItems
            .filter { matchesSettingsSearch(tokens, normalizeSettingsSearchText(it.first)) }
            .map { SettingsSearchResult.Page(it.first, it.second) }
        val rowResults = entries
            .filter { matchesSettingsSearch(tokens, it.searchText) }
            .map { entry ->
                SettingsSearchResult.Row(
                    label = entry.title,
                    target = entry.target,
                    highlightKey = entry.key,
                    summary = listOfNotNull(entry.pageTitle, entry.sectionTitle).joinToString(" › "),
                    iconRes = entry.iconRes,
                )
            }
        results = pageResults + rowResults + profileResults
        resultsFor = searchQuery
        resultsLoading = false
    }

    CouiPageScaffold(
        title = stringResource(R.string.settings),
        modifier = modifier,
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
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
                label = stringResource(R.string.search_hint),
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
                    item(key = "cat-network") {
                        PreferenceCategory(title = stringResource(R.string.shell_group_network))
                    }
                    item(key = "network") {
                        SettingsCard(
                            items = networkItems,
                            onSettings = { target ->
                                focusManager.clearFocus()
                                onSettings(target, null)
                            },
                        )
                    }
                    item(key = "cat-general") {
                        PreferenceCategory(title = stringResource(R.string.settings_group_more))
                    }
                    item(key = "general") {
                        SettingsCard(
                            items = generalItems,
                            onSettings = { target ->
                                focusManager.clearFocus()
                                onSettings(target, null)
                            },
                        )
                    }
                    item(key = "shell_tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
                }
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(contentListState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    trackPadding = scope.contentPadding,
                )
            }
            if (searchState.isResultsVisible) {
                val displayQuery = query.trim()
                val waiting = displayQuery.isNotEmpty() && resultsFor != displayQuery
                val loading = waiting || resultsLoading
                LazyColumn(
                    state = resultsListState,
                    modifier = Modifier.couiPageScroll(scope).topAppBarSearchResults(searchState),
                    contentPadding = scope.contentPadding,
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (query.isBlank()) {
                        item(key = "history") {
                            SearchHistory(
                                title = stringResource(R.string.coui_search_history),
                                items = history,
                                onItemClick = { item -> query = item },
                                onClear = {
                                    history = emptyList()
                                    historyPrefs.edit().remove("history").apply()
                                },
                                clearContentDescription = stringResource(R.string.coui_search_history_clear),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    } else if (loading) {
                        item(key = "search-loading") {
                            BasicComponent(title = stringResource(R.string.coui_loading))
                        }
                    } else if (results.isEmpty()) {
                        item(key = "no-results") { EmptyState(title = stringResource(R.string.coui_no_results)) }
                    }
                    if (query.isNotBlank() && !loading) items(
                        results.size,
                        key = { index -> results[index].id },
                    ) { index ->
                        val item = results[index]
                        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                            CardListGroup {
                                item(key = "res-${item.id}") {
                                    val onClick: () -> Unit = {
                                        rememberQuery(query)
                                        focusManager.clearFocus()
                                        searching = false
                                        query = ""
                                        when (item) {
                                            is SettingsSearchResult.Page -> onSettings(item.target, null)
                                            is SettingsSearchResult.Row -> onSettings(item.target, item.highlightKey)
                                            is SettingsSearchResult.Profile -> onOpenProfile(item.profile)
                                        }
                                    }
                                    if (item is SettingsSearchResult.Row) {
                                        val iconRes = item.iconRes
                                        ArrowPreference(
                                            title = item.label,
                                            summary = item.summary,
                                            startAction = if (iconRes != null) {
                                                { SettingRowIcon(iconRes) }
                                            } else {
                                                null
                                            },
                                            onClick = onClick,
                                        )
                                    } else {
                                        ArrowPreference(title = item.label, onClick = onClick)
                                    }
                                }
                            }
                        }
                    }
                    item(key = "search-tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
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
private fun SettingsCard(
    items: List<Pair<String, SettingsTarget>>,
    onSettings: (SettingsTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        CardListGroup {
            items.forEachIndexed { index, (label, target) ->
                item(key = "setting-$index") {
                    ArrowPreference(title = label, onClick = { onSettings(target) })
                }
            }
        }
    }
}
