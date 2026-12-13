package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager

/**
 * The 首页 tab: a Mishka-style card flow with no search bar — the connection card first, then the
 * speed / traffic overview, then the tools grid. On wide windows the cards lay out in two columns.
 */
@Composable
fun HomeTabPage(
    onStartRequest: () -> Unit,
    onTools: (ToolTarget) -> Unit,
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val state = rememberServiceState()
    val speed = rememberSpeed()
    val dataVersion = rememberDataVersion()

    val profileName = remember(dataVersion, state) {
        runCatching { ProfileManager.getProfile(DataStore.selectedProxy)?.displayName() }.getOrNull()
    }
    val groupName = remember(dataVersion) { runCatching { GroupRepo.current().displayName() }.getOrNull() }

    val wide = isWideWindow()
    CouiPageScaffold(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = wide,
    ) { scope ->
        if (wide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(scope.contentPadding)
                    .verticalScroll(rememberScrollState())
                    .nestedScroll(scope.scrollBehavior.nestedScrollConnection),
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    HomeStatusCard(
                        state = state,
                        profileName = profileName,
                        groupName = groupName,
                        onStartRequest = onStartRequest,
                    )
                    HomeSpeedCard(speed = speed)
                }
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    HomeToolsGrid(onTools = onTools)
                    Spacer(Modifier.height(24.dp))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.couiPageScroll(scope),
                contentPadding = scope.contentPadding,
            ) {
                item(key = "status") {
                    HomeStatusCard(
                        state = state,
                        profileName = profileName,
                        groupName = groupName,
                        onStartRequest = onStartRequest,
                    )
                }
                item(key = "speed") { HomeSpeedCard(speed = speed) }
                item(key = "tools") { HomeToolsGrid(onTools = onTools) }
                item(key = "shell_tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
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
    Subscriptions, Core, Warp, XrayGeo, Backup, WebDav, About, Update,
}
