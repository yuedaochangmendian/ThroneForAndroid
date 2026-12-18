package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.CompleteState
import io.github.suqi8.coui.kmp.basic.CompleteStateType
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ListDetailLayout
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.TopTips
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CouiPageScaffold
import io.nekohasekai.sagernet.coui.ui.couiPageScroll
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.R
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The 首页 tab: the live-graph card (a fixed-height preview that opens the graphs page), the tools
 * row and the connection card at the bottom. The connection card carries the start/stop button and
 * runs a URL-test latency check when tapped without leaving the page. A finished connection
 * transition plays the COUI complete-state animation; a denied VPN permission keeps a retryable
 * notice above the cards. On wide windows the official list-detail layout puts the connection
 * column beside the tools.
 */
@Composable
fun HomeTabPage(
    onTools: (ToolTarget) -> Unit,
    onStartRequest: () -> Unit,
    modifier: Modifier = Modifier,
    vpnDenied: Boolean = false,
    onDismissVpnDenied: () -> Unit = {},
    bottomInset: Dp = 0.dp,
    active: Boolean = true,
    onBackdrop: ((LayerBackdrop?) -> Unit)? = null,
) {
    val wide = isWideWindow()
    val state = rememberServiceState()
    val error by ServiceBridge.error.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val showMessage: (String) -> Unit = { message ->
        coroutineScope.launch { snackbar.showSnackbar(message) }
    }

    // The last finished transition: Connected plays the success animation, a stop after an error
    // message the failed one. It clears itself so the card flow returns to normal. The error is read
    // through rememberUpdatedState so a message arriving one frame after the state still counts.
    var complete by remember { mutableStateOf<CompleteStateType?>(null) }
    var completeGeneration by remember { mutableIntStateOf(0) }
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
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = wide,
        snackbarHostState = snackbar,
        onBackdrop = onBackdrop,
    ) { scope ->
        val notice = @Composable {
            TopTips(
                text = stringResource(R.string.coui_vpn_denied_tip),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                visible = vpnDenied,
                startIcon = { Icon(imageVector = COUIIcons.Info, contentDescription = null) },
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
            ListDetailLayout(
                list = {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(scope.contentPadding)
                            .verticalScroll(rememberScrollState())
                            .nestedScroll(scope.scrollBehavior.nestedScrollConnection),
                    ) {
                        notice()
                        PreferenceCategory(title = stringResource(R.string.live_graphs))
                        HomeGraphCard(onOpen = { onTools(ToolTarget.Graphs) }, active = active)
                        HomeStartCard(onStartRequest = onStartRequest, onMessage = showMessage)
                        feedback()
                        Spacer(Modifier.height(bottomInset + 24.dp))
                    }
                },
                detail = {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(scope.contentPadding)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        HomeToolsGrid(onTools = onTools)
                        Spacer(Modifier.height(bottomInset + 24.dp))
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyColumn(
                modifier = Modifier.couiPageScroll(scope),
                contentPadding = scope.contentPadding,
                flingBehavior = rememberCOUIFlingBehavior(),
            ) {
                item(key = "vpn_denied") { notice() }
                item(key = "cat_graphs") { PreferenceCategory(title = stringResource(R.string.live_graphs)) }
                item(key = "graphs") { HomeGraphCard(onOpen = { onTools(ToolTarget.Graphs) }, active = active) }
                item(key = "tools") { HomeToolsGrid(onTools = onTools) }
                item(key = "start") {
                    HomeStartCard(onStartRequest = onStartRequest, onMessage = showMessage)
                }
                item(key = "complete") { feedback() }
                item(key = "shell_tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
            }
        }
    }
}

/** Bytes per second as a short rate string (the StatsBar's format). */
fun formatRate(bytesPerSecond: Long): String = formatScaled(bytesPerSecond, "/s")

/** Bytes as a short size string. */
fun formatBytes(bytes: Long): String = formatScaled(bytes)

private fun formatScaled(value: Long, suffix: String = ""): String {
    val b = value.coerceAtLeast(0)
    return when {
        b >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB$suffix", b / 1_000_000_000.0)
        b >= 1_000_000 -> String.format(Locale.US, "%.1f MB$suffix", b / 1_000_000.0)
        b >= 1_000 -> String.format(Locale.US, "%.1f KB$suffix", b / 1_000.0)
        else -> "$b B$suffix"
    }
}

enum class ToolTarget { Graphs, Logs, Dashboard, Diagnostics, Update, CoreGroups }

enum class SettingsTarget {
    General, Appearance, Inbound, Tun, Routing, Dns, DnsAdvanced, Presets, Testing,
    Subscriptions, Core, Warp, Backup, WebDav, About, Update, Root,
}
