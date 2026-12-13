package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference

/**
 * The ColorOS Settings-home page: the connection card first, then the 配置 / 工具 / 设置 groups.
 * Every entry pushes a page; the connection switch acts on the running service directly.
 */
@Composable
fun HomePage(
    onProfiles: () -> Unit,
    onGroups: () -> Unit,
    onTools: (ToolTarget) -> Unit,
    onSettings: (SettingsTarget) -> Unit,
    onStartRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberServiceState()
    val speed = rememberSpeed()
    val dataVersion = rememberDataVersion()

    val profileName = remember(dataVersion, state) {
        runCatching { ProfileManager.getProfile(DataStore.selectedProxy)?.displayName() }.getOrNull()
    }
    val groupName = remember(dataVersion) { runCatching { GroupRepo.current().displayName() }.getOrNull() }

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val pageListState = rememberLazyListState()

    val settingsItems = listOf(
        stringResource(R.string.settings_general) to SettingsTarget.General,
        stringResource(R.string.settings_appearance) to SettingsTarget.Appearance,
        stringResource(R.string.settings_inbound) to SettingsTarget.Inbound,
        stringResource(R.string.settings_tun) to SettingsTarget.Tun,
        stringResource(R.string.settings_routing) to SettingsTarget.Routing,
        stringResource(R.string.settings_dns) to SettingsTarget.Dns,
        stringResource(R.string.settings_presets) to SettingsTarget.Presets,
        stringResource(R.string.settings_testing) to SettingsTarget.Testing,
        stringResource(R.string.subscriptions) to SettingsTarget.Subscriptions,
        stringResource(R.string.settings_core) to SettingsTarget.Core,
        stringResource(R.string.settings_backup) to SettingsTarget.Backup,
        stringResource(R.string.menu_about) to SettingsTarget.About,
    )
    val results: List<Pair<String, SettingsTarget?>> = remember(query, dataVersion) {
        if (query.isBlank()) emptyList()
        else {
            val q = query.trim().lowercase()
            val profiles = runCatching {
                SagerDatabase.proxyDao.getAll()
                    .filter { it.displayName().lowercase().contains(q) }
                    .map { it.displayName() to null }
            }.getOrDefault(emptyList())
            val settings = settingsItems.filter { it.first.lowercase().contains(q) }
                .map { it.first to it.second as SettingsTarget? }
            profiles + settings
        }
    }

    CouiPageScaffold(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { searching = it; if (!it) query = "" },
                cancelText = stringResource(android.R.string.cancel),
                label = stringResource(R.string.search_hint),
            )
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                LazyColumn(
                    state = pageListState,
                    modifier = Modifier.couiPageScroll(scope).topAppBarSearchContent(searchState),
                    contentPadding = scope.contentPadding,
                ) { homeItems(state, speed, profileName, groupName, onProfiles, onGroups, onTools, onSettings, onStartRequest) }
            }
            if (searchState.isResultsVisible) {
                LazyColumn(
                    modifier = Modifier.couiPageScroll(scope).topAppBarSearchResults(searchState),
                    contentPadding = scope.contentPadding,
                ) {
                    items(results.size) { i ->
                        val (label, target) = results[i]
                        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                            CardListGroup {
                                item(key = "res-$i") {
                                    ArrowPreference(
                                        title = label,
                                        onClick = {
                                            searching = false; query = ""
                                            if (target != null) onSettings(target) else onProfiles()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The home page's grouped cards, shared by the page list and (behind) the search results. */
private fun LazyListScope.homeItems(
    state: BaseService.State,
    speed: SpeedDisplayData,
    profileName: String?,
    groupName: String?,
    onProfiles: () -> Unit,
    onGroups: () -> Unit,
    onTools: (ToolTarget) -> Unit,
    onSettings: (SettingsTarget) -> Unit,
    onStartRequest: () -> Unit,
) {
        item(key = "connection") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "conn-switch") {
                        SwitchPreference(
                            checked = state.canStop,
                            onCheckedChange = { on ->
                                if (on) onStartRequest() else ServiceBridge.stop()
                            },
                            title = stringResource(
                                when (state) {
                                    BaseService.State.Connected -> R.string.vpn_connected
                                    BaseService.State.Connecting -> R.string.connecting
                                    BaseService.State.Stopping -> R.string.disconnect
                                    else -> R.string.not_connected
                                }
                            ),
                            summary = if (state.connected) {
                                "↑ ${formatRate(speed.txRateProxy)}  ↓ ${formatRate(speed.rxRateProxy)}"
                            } else {
                                groupName ?: ""
                            },
                        )
                    }
                    item(key = "conn-profile") {
                        BasicComponent(
                            title = stringResource(R.string.profile_config),
                            summary = profileName ?: stringResource(R.string.not_connected),
                            onClick = onProfiles,
                        )
                    }
                }
            }
        }

        item(key = "cat-config") { PreferenceCategory(title = stringResource(R.string.menu_configuration)) }
        item(key = "config") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "profiles") {
                        ArrowPreference(
                            title = stringResource(R.string.menu_configuration),
                            summary = profileName ?: "",
                            onClick = onProfiles,
                        )
                    }
                    item(key = "groups") {
                        ArrowPreference(
                            title = stringResource(R.string.menu_group),
                            onClick = onGroups,
                        )
                    }
                }
            }
        }

        item(key = "cat-tools") { PreferenceCategory(title = stringResource(R.string.menu_tools)) }
        item(key = "tools") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "graphs") { ArrowPreference(title = stringResource(R.string.live_graphs), onClick = { onTools(ToolTarget.Graphs) }) }
                    item(key = "logs") { ArrowPreference(title = stringResource(R.string.menu_log), onClick = { onTools(ToolTarget.Logs) }) }
                    item(key = "dashboard") { ArrowPreference(title = stringResource(R.string.menu_dashboard), onClick = { onTools(ToolTarget.Dashboard) }) }
                    item(key = "diagnostics") { ArrowPreference(title = stringResource(R.string.settings_diagnostics), onClick = { onTools(ToolTarget.Diagnostics) }) }
                    item(key = "update") { ArrowPreference(title = stringResource(R.string.update_check), onClick = { onTools(ToolTarget.Update) }) }
                }
            }
        }

        item(key = "cat-settings") { PreferenceCategory(title = stringResource(R.string.settings)) }
        item(key = "settings") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "general") { ArrowPreference(title = stringResource(R.string.settings_general), onClick = { onSettings(SettingsTarget.General) }) }
                    item(key = "appearance") { ArrowPreference(title = stringResource(R.string.settings_appearance), onClick = { onSettings(SettingsTarget.Appearance) }) }
                    item(key = "inbound") { ArrowPreference(title = stringResource(R.string.settings_inbound), onClick = { onSettings(SettingsTarget.Inbound) }) }
                    item(key = "tun") { ArrowPreference(title = stringResource(R.string.settings_tun), onClick = { onSettings(SettingsTarget.Tun) }) }
                    item(key = "routing") { ArrowPreference(title = stringResource(R.string.settings_routing), onClick = { onSettings(SettingsTarget.Routing) }) }
                    item(key = "dns") { ArrowPreference(title = stringResource(R.string.settings_dns), onClick = { onSettings(SettingsTarget.Dns) }) }
                    item(key = "presets") { ArrowPreference(title = stringResource(R.string.settings_presets), onClick = { onSettings(SettingsTarget.Presets) }) }
                    item(key = "testing") { ArrowPreference(title = stringResource(R.string.settings_testing), onClick = { onSettings(SettingsTarget.Testing) }) }
                    item(key = "subscriptions") { ArrowPreference(title = stringResource(R.string.subscriptions), onClick = { onSettings(SettingsTarget.Subscriptions) }) }
                    item(key = "core") { ArrowPreference(title = stringResource(R.string.settings_core), onClick = { onSettings(SettingsTarget.Core) }) }
                    item(key = "backup") { ArrowPreference(title = stringResource(R.string.settings_backup), onClick = { onSettings(SettingsTarget.Backup) }) }
                    item(key = "about") { ArrowPreference(title = stringResource(R.string.menu_about), onClick = { onSettings(SettingsTarget.About) }) }
                }
            }
        }
}

/** Bytes per second as a short rate string (the StatsBar's format). */
fun formatRate(bytesPerSecond: Long): String {
    val b = bytesPerSecond.coerceAtLeast(0)
    return when {
        b >= 1_000_000_000 -> String.format("%.1f GB/s", b / 1_000_000_000.0)
        b >= 1_000_000 -> String.format("%.1f MB/s", b / 1_000_000.0)
        b >= 1_000 -> String.format("%.1f KB/s", b / 1_000.0)
        else -> "$b B/s"
    }
}

/** Bytes as a short size string. */
fun formatBytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0)
    return when {
        b >= 1_000_000_000 -> String.format("%.1f GB", b / 1_000_000_000.0)
        b >= 1_000_000 -> String.format("%.1f MB", b / 1_000_000.0)
        b >= 1_000 -> String.format("%.1f KB", b / 1_000.0)
        else -> "$b B"
    }
}

enum class ToolTarget { Graphs, Logs, Dashboard, Diagnostics, Update }

enum class SettingsTarget {
    General, Appearance, Inbound, Tun, Routing, Dns, DnsAdvanced, Presets, Testing,
    Subscriptions, Core, Warp, XrayGeo, Backup, WebDav, About,
}
