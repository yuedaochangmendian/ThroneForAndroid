package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Item
import com.itos.coui.layout.rememberCouiImeInsets
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.IconButton
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.KitTextField
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.SearchHistory
import io.nekohasekai.sagernet.database.SagerDatabase

/**
 * The 设置 tab: the settings entries in three groups — Network (inbound / TUN / routing / DNS / presets /
 * core), App (general / appearance / testing) and Data & about (backup / about / check for updates). The
 * global search over profiles and settings lives here.
 */
@Composable
fun SettingsTabPage(
    onSettings: (SettingsTarget) -> Unit,
    onOpenProfiles: () -> Unit,
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val dataVersion = rememberDataVersion()
    val context = LocalContext.current
    val colors = CouiPageDefaults.themeColors()

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // The official search-history panel: the last committed queries, persisted across restarts.
    val historyPrefs = remember { context.getSharedPreferences("coui_search", android.content.Context.MODE_PRIVATE) }
    var history by remember {
        mutableStateOf(historyPrefs.getString("history", "").orEmpty().split('\n').filter { it.isNotBlank() })
    }
    fun rememberQuery(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        history = (listOf(q) + history.filter { it != q }).take(12)
        historyPrefs.edit().putString("history", history.joinToString("\n")).apply()
    }

    val networkGroup = stringResource(R.string.shell_group_network)
    val appGroup = stringResource(R.string.shell_group_app)
    val dataGroup = stringResource(R.string.shell_group_data)
    val networkEntries = listOf(
        SettingsEntry(stringResource(R.string.settings_inbound), stringResource(R.string.settings_inbound_sum), networkGroup, KitIcons.Network, SettingsTarget.Inbound),
        SettingsEntry(stringResource(R.string.settings_tun), stringResource(R.string.settings_tun_sum), networkGroup, KitIcons.Shield, SettingsTarget.Tun),
        SettingsEntry(stringResource(R.string.settings_routing), stringResource(R.string.settings_routing_sum), networkGroup, KitIcons.Route, SettingsTarget.Routing),
        SettingsEntry(stringResource(R.string.settings_dns), stringResource(R.string.settings_dns_sum), networkGroup, KitIcons.Globe, SettingsTarget.Dns),
        SettingsEntry(stringResource(R.string.settings_presets), stringResource(R.string.settings_presets_sum), networkGroup, KitIcons.Layers, SettingsTarget.Presets),
        SettingsEntry(stringResource(R.string.settings_core), stringResource(R.string.settings_core_sum), networkGroup, KitIcons.Cpu, SettingsTarget.Core),
    )
    val appEntries = listOf(
        SettingsEntry(stringResource(R.string.settings_general), stringResource(R.string.settings_general_sum), appGroup, KitIcons.Sliders, SettingsTarget.General),
        SettingsEntry(stringResource(R.string.settings_appearance), stringResource(R.string.settings_appearance_sum), appGroup, KitIcons.Palette, SettingsTarget.Appearance),
        SettingsEntry(stringResource(R.string.settings_testing), stringResource(R.string.settings_testing_sum), appGroup, KitIcons.Flask, SettingsTarget.Testing),
    )
    val dataEntries = listOf(
        SettingsEntry(stringResource(R.string.settings_backup), stringResource(R.string.settings_backup_sum), dataGroup, KitIcons.DatabaseBackup, SettingsTarget.Backup),
        SettingsEntry(stringResource(R.string.menu_about), null, dataGroup, KitIcons.Info, SettingsTarget.About),
        SettingsEntry(stringResource(R.string.update_check), null, dataGroup, KitIcons.Update, SettingsTarget.Update),
    )
    val allEntries = networkEntries + appEntries + dataEntries

    val results: List<SettingsSearchResult> = remember(query, dataVersion, allEntries) {
        if (query.isBlank()) {
            emptyList()
        } else {
            val q = query.trim().lowercase()
            val profiles = runCatching {
                SagerDatabase.proxyDao.getAll()
                    .filter { it.displayName().lowercase().contains(q) }
                    .map { profile ->
                        val summary = listOfNotNull(
                            profile.displayType().takeIf { it.isNotEmpty() },
                            profile.displayAddress().takeIf { it.isNotEmpty() },
                        ).joinToString(" · ")
                        SettingsSearchResult(
                            title = profile.displayName(),
                            summary = summary.ifEmpty { null },
                            icon = KitIcons.Profiles,
                            target = null,
                        )
                    }
            }.getOrDefault(emptyList())
            val settings = allEntries.filter {
                it.title.lowercase().contains(q) || it.summary?.lowercase()?.contains(q) == true
            }
                .map { entry ->
                    val summary = listOfNotNull(entry.group, entry.summary)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    SettingsSearchResult(
                        title = entry.title,
                        summary = summary.ifEmpty { null },
                        icon = entry.icon,
                        target = entry.target,
                    )
                }
            profiles + settings
        }
    }

    CouiPageScaffold(
        title = stringResource(R.string.settings),
        modifier = modifier
            .background(CouiTheme.colorScheme.background)
            .windowInsetsPadding(rememberCouiImeInsets()),
        topBarStyle = if (searching) CouiTopBarStyle.Small else CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        actions = {
            IconButton(
                onClick = {
                    if (searching) {
                        searching = false
                        query = ""
                    } else {
                        searching = true
                    }
                },
            ) {
                Icon(
                    modifier = Modifier.size(24.dp),
                    imageVector = if (searching) KitIcons.Close else KitIcons.Search,
                    contentDescription = stringResource(
                        if (searching) R.string.navigation_close else R.string.search_hint,
                    ),
                )
            }
        },
        topBarBottomContent = {
            if (searching) {
                KitTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = stringResource(R.string.search_hint),
                    autoFocus = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                )
            }
        },
    ) { scope ->
        Box(Modifier.fillMaxWidth()) {
            if (!searching) {
                LazyColumn(
                    modifier = Modifier.couiPageScroll(scope),
                    contentPadding = scope.contentPadding,
                ) {
                    item(key = "cat-network") { PreferenceCategory(title = networkGroup) }
                    item(key = "network") { SettingsCard(entries = networkEntries, onSettings = onSettings) }
                    item(key = "cat-app") { PreferenceCategory(title = appGroup) }
                    item(key = "app") { SettingsCard(entries = appEntries, onSettings = onSettings) }
                    item(key = "cat-data") { PreferenceCategory(title = dataGroup) }
                    item(key = "data") { SettingsCard(entries = dataEntries, onSettings = onSettings) }
                    item(key = "shell_tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
                }
            } else if (query.isBlank()) {
                LazyColumn(
                    modifier = Modifier.couiPageScroll(scope),
                    contentPadding = scope.contentPadding,
                ) {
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
                    item(key = "search-tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.couiPageScroll(scope),
                    contentPadding = scope.contentPadding,
                ) {
                    if (results.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = KitIcons.SearchEmpty,
                                title = stringResource(R.string.coui_no_results, query.trim()),
                            )
                        }
                    }
                    items(results.size) { i ->
                        val result = results[i]
                        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                            CardListGroup {
                                item(key = "res-$i") {
                                    SettingsRow(
                                        title = result.title,
                                        summary = result.summary,
                                        icon = result.icon,
                                        onClick = {
                                            rememberQuery(query)
                                            searching = false
                                            query = ""
                                            val target = result.target
                                            if (target != null) onSettings(target) else onOpenProfiles()
                                        },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "search-tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
                }
            }
        }
    }
}

private data class SettingsEntry(
    val title: String,
    val summary: String?,
    val group: String,
    val icon: ImageVector,
    val target: SettingsTarget,
)

private data class SettingsSearchResult(
    val title: String,
    val summary: String?,
    val icon: ImageVector?,
    val target: SettingsTarget?,
)

@Composable
private fun SettingsRow(
    title: String,
    summary: String?,
    icon: ImageVector?,
    onClick: () -> Unit,
) {
    val colors = CouiPageDefaults.themeColors()
    val leading: (@Composable () -> Unit)? = if (icon != null) {
        {
            Icon(
                modifier = Modifier.size(24.dp),
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
            )
        }
    } else {
        null
    }
    val summaryContent: (@Composable () -> Unit)? = if (!summary.isNullOrEmpty()) {
        { Text(text = summary, kind = CouiTextKind.ItemSummary, color = colors.summary) }
    } else {
        null
    }
    Item(
        onClick = onClick,
        icon = leading,
        title = { Text(text = title, kind = CouiTextKind.ItemTitle, color = colors.title) },
        summary = summaryContent,
        trailing = {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = KitIcons.ChevronRight,
                contentDescription = null,
                tint = colors.summary,
            )
        },
    )
}

@Composable
private fun SettingsCard(
    entries: List<SettingsEntry>,
    onSettings: (SettingsTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        CardListGroup {
            entries.forEachIndexed { index, entry ->
                item(key = "setting-$index") {
                    SettingsRow(
                        title = entry.title,
                        summary = entry.summary,
                        icon = entry.icon,
                        onClick = { onSettings(entry.target) },
                    )
                }
            }
        }
    }
}
