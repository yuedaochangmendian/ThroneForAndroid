package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.text.rememberCouiTextStyle
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.KitColors
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.MarqueeText
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ui.test.RowPhase
import io.nekohasekai.sagernet.ui.test.TestSessionClient
import moe.matsuri.nb4a.Protocols

/**
 * The home live-graph card: the same sparkline the graphs page draws, at a compact height while
 * there is no connection or traffic yet and at the regular height once the service is running.
 * Tapping it opens the full graphs page (the card is a preview, not a second chart implementation).
 */
@Composable
fun HomeGraphCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state = rememberServiceState()
    val speed = rememberSpeed()
    val active = state.connected || speed.txRateProxy > 0 || speed.rxRateProxy > 0
    val colors = CouiPageDefaults.themeColors()
    Card(
        onClick = onOpen,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp)
            .height(if (active) 180.dp else 140.dp),
    ) {
        if (active) {
            // Inner padding like the reference card: without it the header row sits on the card edge and clips.
            GraphsContent(compact = true, modifier = Modifier.fillMaxSize().padding(16.dp))
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    modifier = Modifier.size(36.dp),
                    imageVector = KitIcons.Graph,
                    contentDescription = null,
                    tint = colors.summary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.not_connected),
                    kind = CouiTextKind.ItemSummary,
                    color = colors.summary,
                )
            }
        }
    }
}

/**
 * The home connection card: the state as the row title, the selected profile and latency as its
 * summary, the start/stop control on the right (a filled circular Play/Pause button). Tapping
 * anywhere on the left column starts a URL test — of the running connection when the service is
 * up, otherwise of the selected profile. It is a plain list item near the top of the home page,
 * not a floating capsule.
 *
 * The latency shown here is re-read from the profile row whenever [TestSessionClient] reports a
 * result: :bg persists results to `ProxyEntity.latency` without bumping the Compose data version.
 */
@Composable
fun HomeStartCard(onStartRequest: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state = rememberServiceState()
    val dataVersion = rememberDataVersion()
    val testState by TestSessionClient.state.collectAsStateWithLifecycle()

    // A session publishes only through its own StateFlow (the database write does not bump
    // ServiceBridge.dataVersion), so results are picked up by re-reading on every transition.
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(testState.session, testState.done, testState.running) { revision++ }

    val selectedId = remember(dataVersion) { DataStore.selectedProxy }
    val profile = remember(selectedId, dataVersion, revision) {
        runCatching { ProfileManager.getProfile(selectedId) }.getOrNull()
    }
    val groupName = remember(dataVersion, revision) {
        runCatching { GroupRepo.current().displayName() }.getOrNull()
    }
    val nodeName = profile?.displayName()?.takeIf { it.isNotBlank() } ?: groupName.orEmpty()

    val onTap: () -> Unit = {
        when {
            // The running connection is measured through its own proxy outbound, the same path the
            // notification's test uses: a probe box would dial the node from scratch (cold DNS + TLS
            // under the whole budget) and report timeouts the live tunnel does not have.
            state.canStop -> if (!TestSessionClient.startCurrent(TestSpec.KIND_URL)) {
                Toast.makeText(context, R.string.test_panel_failure_busy, Toast.LENGTH_SHORT).show()
            }

            selectedId <= 0L -> Toast.makeText(context, R.string.select_profile, Toast.LENGTH_SHORT).show()

            else -> {
                val groupId = runCatching { ProfileManager.getProfile(selectedId)?.groupId ?: 0L }
                    .getOrDefault(0L)
                if (!TestSessionClient.startProfiles(TestSpec.KIND_URL, listOf(selectedId), groupId)) {
                    Toast.makeText(context, R.string.test_panel_failure_busy, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val colors = CouiPageDefaults.themeColors()
    // A finished current-connection test is shown, never stored: read its verdict from the session
    // row, else the card would keep the profile's last stored (probe) result.
    val currentRow = testState.rows[ProfileManager.runningProfileId()]?.takeIf { it.phase == RowPhase.DONE }
    val shownLatency = currentRow?.latency ?: profile?.latency ?: 0
    val shownError = currentRow?.error?.takeIf { it.isNotEmpty() } ?: profile?.testError
    val latency = latencyText(shownLatency, shownError, testState.running)
    val stateLabel = serviceStateLabel(state)
    val buttonColors = CouiButtonDefaults.primaryColors(
        if (state.canStop) KitColors.destructive() else colors.accent,
    )
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp),
    ) {
        // State / node / latency on the left (whole column tests latency), the 56dp Play/Pause
        // circle on the right.
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Item(
                modifier = Modifier.weight(1f),
                enabled = true,
                onClick = onTap,
                title = {
                    Text(text = stateLabel, kind = CouiTextKind.ItemTitle, color = colors.title)
                },
                summary = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (nodeName.isNotBlank()) {
                            // The selected node under the state title: long subscription names run as a marquee.
                            MarqueeText(
                                text = nodeName,
                                style = rememberCouiTextStyle(CouiTextKind.ItemSummary),
                                color = colors.summary,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(text = latency, kind = CouiTextKind.ItemSummary, color = colors.summary)
                    }
                },
            )
            Button(
                onClick = { if (state.canStop) ServiceBridge.stop() else onStartRequest() },
                modifier = Modifier.size(56.dp),
                style = CouiButtonStyle.Primary,
                colors = buttonColors,
                contentPadding = PaddingValues(0.dp),
            ) {
                Icon(
                    modifier = Modifier.size(24.dp),
                    imageVector = if (state.canStop) KitIcons.Pause else KitIcons.Play,
                    contentDescription = stringResource(
                        if (state.canStop) R.string.disconnect else R.string.connect,
                    ),
                )
            }
        }
    }
}

/** The tools card: the logs / dashboard / diagnostics entries in one row of three. */
@Composable
fun HomeToolsGrid(onTools: (ToolTarget) -> Unit, modifier: Modifier = Modifier) {
    val cells = listOf(
        ToolCell(R.string.menu_log, KitIcons.Logs, ToolTarget.Logs),
        ToolCell(R.string.menu_dashboard, KitIcons.Dashboard, ToolTarget.Dashboard),
        ToolCell(R.string.settings_diagnostics, KitIcons.Diagnostics, ToolTarget.Diagnostics),
    )
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            cells.forEach { cell ->
                ToolCellItem(cell = cell, modifier = Modifier.weight(1f), onClick = { onTools(cell.target) })
            }
        }
    }
}

private class ToolCell(val labelRes: Int, val icon: ImageVector, val target: ToolTarget)

@Composable
private fun ToolCellItem(cell: ToolCell, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = CouiPageDefaults.themeColors()
    Button(
        onClick = onClick,
        modifier = modifier,
        style = CouiButtonStyle.Transparent,
        contentPadding = PaddingValues(vertical = 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                imageVector = cell.icon,
                contentDescription = null,
                tint = colors.title,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(cell.labelRes),
                kind = CouiTextKind.ItemSummary,
                color = colors.title,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/** The connection state as the card title: connected / connecting / stopping / not connected. */
@Composable
private fun serviceStateLabel(state: BaseService.State): String = stringResource(
    when (state) {
        BaseService.State.Connected -> R.string.widget_connected
        BaseService.State.Connecting -> R.string.connecting
        BaseService.State.Stopping -> R.string.stopping
        else -> R.string.not_connected
    },
)

/** The latency column: the profile summary's wording, or the testing hint while a session runs. */
@Composable
private fun latencyText(latency: Int, error: String?, testing: Boolean): String {
    val context = LocalContext.current
    if (testing) return stringResource(R.string.connection_test_testing)
    return when {
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> context.getString(R.string.test_connect_ok)
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> context.getString(R.string.test_unknown)
        latency < 0 -> error?.takeIf { it.isNotEmpty() }?.let(Protocols::genFriendlyMsg)
            ?: context.getString(R.string.unavailable)
        latency > 0 -> "$latency ms"
        else -> "—"
    }
}
