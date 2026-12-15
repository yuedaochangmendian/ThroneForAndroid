package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.icon.Icon
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.coui.kit.CompleteState
import io.nekohasekai.sagernet.coui.kit.CompleteStateType
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.TopTips
import kotlinx.coroutines.delay

/**
 * The 首页 tab: the connection card first (flexible top of the first screen), then the live-graph
 * preview, the tools row and the connection feedback. The connection card carries the start/stop
 * button and the latency test, as a plain list item rather than a floating capsule. A finished
 * connection transition plays the COUI complete-state animation; a denied VPN permission keeps a
 * retryable notice above the cards. On wide windows the list column puts the connection card above
 * the graph and the tools column sits beside it.
 */
@Composable
fun HomeTabPage(
    onTools: (ToolTarget) -> Unit,
    onStartRequest: () -> Unit,
    vpnDenied: Boolean = false,
    onDismissVpnDenied: () -> Unit = {},
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val wide = isWideWindow()
    val state = rememberServiceState()
    val error by ServiceBridge.error.collectAsStateWithLifecycle()

    // The last finished transition: Connected plays the success animation, a stop after an error
    // message the failed one. It clears itself so the card flow returns to normal. The error is read
    // through rememberUpdatedState so a message arriving one frame after the state still counts.
    var complete by remember { mutableStateOf<CompleteStateType?>(null) }
    var completeGeneration by remember { mutableStateOf(0) }
    var previous by remember { mutableStateOf(state) }
    val currentError by rememberUpdatedState(error)
    LaunchedEffect(state) {
        val before = previous
        previous = state
        when {
            state == BaseService.State.Connected && before != BaseService.State.Connected -> {
                complete = CompleteStateType.Success
                completeGeneration++
            }
            (state == BaseService.State.Stopped || state == BaseService.State.Idle) &&
                (before == BaseService.State.Connecting || before == BaseService.State.Stopping) -> {
                // The error message may land a frame later than the state; give it one beat.
                delay(150)
                if (currentError != null) {
                    complete = CompleteStateType.Failed
                    completeGeneration++
                }
            }
        }
    }
    LaunchedEffect(completeGeneration) {
        if (complete != null) {
            delay(2600)
            complete = null
        }
    }

    CouiPageScaffold(
        title = stringResource(R.string.app_name),
        modifier = modifier,
        topBarStyle = CouiTopBarStyle.Large,
        wide = wide,
    ) { scope ->
        val notice = @Composable {
            TopTips(
                text = stringResource(R.string.coui_vpn_denied_tip),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                visible = vpnDenied,
                startIcon = {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = KitIcons.Info,
                        contentDescription = null,
                    )
                },
                actionText = stringResource(R.string.coui_vpn_denied_action),
                onAction = {
                    onDismissVpnDenied()
                    onStartRequest()
                },
                onClose = onDismissVpnDenied,
            )
        }
        val feedback = @Composable {
            val kind = complete
            if (kind != null) {
                CompleteState(
                    title = stringResource(
                        if (kind == CompleteStateType.Success) R.string.coui_connect_success
                        else R.string.coui_connect_failed,
                    ),
                    subtitle = if (kind == CompleteStateType.Failed) error else null,
                    type = kind,
                    replayKey = completeGeneration,
                    animationSize = 72.dp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(scope.contentPadding)
                        .verticalScroll(rememberScrollState())
                        .then(
                            scope.scrollBehavior?.let { Modifier.nestedScroll(it.nestedScrollConnection) }
                                ?: Modifier,
                        ),
                ) {
                    notice()
                    HomeStartCard(onStartRequest = onStartRequest)
                    feedback()
                    PreferenceCategory(title = stringResource(R.string.live_graphs))
                    HomeGraphCard(onOpen = { onTools(ToolTarget.Graphs) })
                    Spacer(Modifier.height(bottomInset + 24.dp))
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(scope.contentPadding)
                        .verticalScroll(rememberScrollState())
                        .then(
                            scope.scrollBehavior?.let { Modifier.nestedScroll(it.nestedScrollConnection) }
                                ?: Modifier,
                        ),
                ) {
                    HomeToolsGrid(onTools = onTools)
                    Spacer(Modifier.height(bottomInset + 24.dp))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.couiPageScroll(scope),
                contentPadding = scope.contentPadding,
            ) {
                item(key = "vpn_denied") { notice() }
                item(key = "start") { HomeStartCard(onStartRequest = onStartRequest) }
                item(key = "complete") { feedback() }
                item(key = "cat_graphs") { PreferenceCategory(title = stringResource(R.string.live_graphs)) }
                item(key = "graphs") { HomeGraphCard(onOpen = { onTools(ToolTarget.Graphs) }) }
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
    Subscriptions, Core, Warp, Backup, WebDav, About, Update,
}
