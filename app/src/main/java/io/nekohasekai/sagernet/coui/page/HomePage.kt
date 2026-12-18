@file:OptIn(ExperimentalScrollBarApi::class)

package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.Alignment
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
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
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
    snackbarHostState: SnackbarHostState? = null,
) {
    val wide = isWideWindow()
    val state = rememberServiceState()
    val error by ServiceBridge.error.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val localSnackbar = remember { SnackbarHostState() }
    val snackbar = snackbarHostState ?: localSnackbar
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
        // The home page has no top-bar search, so use the default collapsing large title instead of
        // the 116dp ColorOS Settings home bar (which leaves an empty gap without a search capsule).
        topBarStyle = CouiTopBarStyle.Large,
        wide = wide,
        snackbarHostState = if (snackbarHostState == null) snackbar else null,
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
                    val listScroll = rememberScrollState()
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .couiPageScroll(scope)
                                .fillMaxWidth()
                                .padding(scope.contentPadding)
                                .verticalScroll(listScroll),
                        ) {
                            notice()
                            PreferenceCategory(title = stringResource(R.string.live_graphs))
                            HomeGraphCard(onOpen = { onTools(ToolTarget.Graphs) }, active = active)
                            HomeStartCard(onStartRequest = onStartRequest, onMessage = showMessage)
                            feedback()
                            Spacer(Modifier.height(bottomInset + 24.dp))
                        }
                        VerticalScrollBar(
                            adapter = rememberScrollBarAdapter(listScroll),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                            trackPadding = scope.contentPadding,
                        )
                    }
                },
                detail = {
                    val detailScroll = rememberScrollState()
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .couiPageScroll(scope)
                                .fillMaxWidth()
                                .padding(scope.contentPadding)
                                .verticalScroll(detailScroll),
                        ) {
                            HomeToolsGrid(onTools = onTools)
                            Spacer(Modifier.height(bottomInset + 24.dp))
                        }
                        VerticalScrollBar(
                            adapter = rememberScrollBarAdapter(detailScroll),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                            trackPadding = scope.contentPadding,
                        )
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

private const val UNIT_GB = "GB"
private const val UNIT_MB = "MB"
private const val UNIT_KB = "KB"
private const val UNIT_B = "B"

private fun formatScaled(value: Long, suffix: String = ""): String {
    val b = value.coerceAtLeast(0)
    return when {
        b >= 1_000_000_000 -> String.format(Locale.US, "%.1f $UNIT_GB$suffix", b / 1_000_000_000.0)
        b >= 1_000_000 -> String.format(Locale.US, "%.1f $UNIT_MB$suffix", b / 1_000_000.0)
        b >= 1_000 -> String.format(Locale.US, "%.1f $UNIT_KB$suffix", b / 1_000.0)
        else -> "$b $UNIT_B$suffix"
    }
}

enum class ToolTarget { Graphs, Logs, Dashboard, Diagnostics, Update, CoreGroups }

enum class SettingsTarget(val titleRes: Int, val xmlRes: Int? = null) {
    General(R.string.settings_general, R.xml.settings_general),
    Appearance(R.string.settings_appearance, R.xml.settings_appearance),
    Inbound(R.string.settings_inbound, R.xml.settings_inbound),
    Tun(R.string.settings_tun, R.xml.settings_tun),
    Routing(R.string.settings_routing, R.xml.settings_routing),
    Dns(R.string.settings_dns, R.xml.settings_dns),
    DnsAdvanced(R.string.dns_advanced, R.xml.settings_dns_advanced),
    Presets(R.string.settings_presets, R.xml.settings_presets),
    Testing(R.string.settings_testing, R.xml.settings_testing),
    Subscriptions(R.string.subscriptions, R.xml.settings_subscriptions),
    Core(R.string.settings_core, R.xml.settings_core),
    Warp(R.string.warp_page_title, R.xml.settings_warp),
    Backup(R.string.settings_backup),
    WebDav(R.string.webdav_settings),
    About(R.string.menu_about),
    Update(R.string.update_check),
    Root(R.string.root_page_title),
}
