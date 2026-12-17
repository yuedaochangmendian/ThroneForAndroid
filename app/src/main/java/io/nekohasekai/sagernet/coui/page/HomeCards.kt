package io.nekohasekai.sagernet.coui.page

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.MarqueeText
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Notes
import io.github.suqi8.coui.kmp.icon.extended.Pause
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.preference.StatusSwitchingPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.coui.state.noServiceChecksEnabled
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.rememberSelectionVersion
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.matsuri.Protocols
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.test.RowPhase
import io.nekohasekai.sagernet.ui.test.TestSessionClient

/**
 * The home live-graph card: the same sparkline the graphs page draws, at a fixed height. Tapping it
 * opens the full graphs page (the card is a preview, not a second chart implementation).
 */
@Composable
fun HomeGraphCard(onOpen: () -> Unit, modifier: Modifier = Modifier, active: Boolean = true) {
    Card(
        onClick = onOpen,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
            .height(200.dp),
    ) {
        // Inner padding like the reference card: without it the header row sits on the card edge and clips.
        GraphsContent(compact = true, modifier = Modifier.fillMaxSize().padding(16.dp), active = active)
    }
}

/**
 * The home connection card: the official [StatusSwitchingPreference] connection row — the state as
 * the row title, the selected profile and latency as its summary, the start/stop control on the
 * right (a filled circular Play/Pause, the COUI rotating indicator while connecting or stopping).
 * Tapping anywhere but the button starts a URL test — of the running connection when the service is
 * up, otherwise of the selected profile. It is a plain list item at the bottom of the home page,
 * not a floating capsule.
 *
 * The latency shown here is re-read from the profile row whenever [TestSessionClient] reports a
 * result: :bg persists results to `ProxyEntity.latency` without bumping the Compose data version.
 */
@Composable
fun HomeStartCard(
    onStartRequest: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTestPanel: () -> Unit = {},
    onOpenServiceChecks: () -> Unit = {},
) {
    val context = LocalContext.current
    val state = rememberServiceState()
    val dataVersion = rememberDataVersion()
    val selectionVersion = rememberSelectionVersion()
    val testState by TestSessionClient.state.collectAsStateWithLifecycle()
    var actionMenu by remember { mutableStateOf(false) }

    // A session publishes only through its own StateFlow (the database write does not bump
    // ServiceBridge.dataVersion), so results are picked up by re-reading on every transition.
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(testState.session, testState.done, testState.running) { revision++ }

    val selectedId = remember(dataVersion, selectionVersion) { DataStore.selectedProxy }
    val profile = remember(selectedId, dataVersion, selectionVersion, revision) {
        runCatching { ProfileManager.getProfile(selectedId) }.getOrNull()
    }
    val groupName = remember(dataVersion, selectionVersion, revision) {
        runCatching { GroupRepo.current().displayName() }.getOrNull()
    }
    val title = profile?.displayName()?.takeIf { it.isNotBlank() } ?: groupName.orEmpty()

    val onTap: () -> Unit = {
        when {
            // The running connection is measured through its own proxy outbound, the same path the
            // notification's test uses: a probe box would dial the node from scratch (cold DNS + TLS
            // under the whole budget) and report timeouts the live tunnel does not have.
            state.canStop -> if (TestSessionClient.startCurrent(TestSpec.KIND_URL)) {
                onOpenTestPanel()
            } else {
                Toast.makeText(context, R.string.test_panel_failure_busy, Toast.LENGTH_SHORT).show()
            }

            selectedId <= 0L -> Toast.makeText(context, R.string.select_profile, Toast.LENGTH_SHORT).show()

            else -> {
                val groupId = runCatching { ProfileManager.getProfile(selectedId)?.groupId ?: 0L }
                    .getOrDefault(0L)
                if (TestSessionClient.startProfiles(TestSpec.KIND_URL, listOf(selectedId), groupId)) {
                    onOpenTestPanel()
                } else {
                    Toast.makeText(context, R.string.test_panel_failure_busy, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val colors = COUITheme.colorScheme
    val switching = state == BaseService.State.Connecting || state == BaseService.State.Stopping
    // A finished current-connection test is shown, never stored: read its verdict from the session
    // row, else the card would keep the profile's last stored (probe) result.
    val currentRow = testState.rows[ProfileManager.runningProfileId()]?.takeIf { it.phase == RowPhase.DONE }
    val shownLatency = currentRow?.latency ?: profile?.latency ?: 0
    val shownError = currentRow?.error?.takeIf { it.isNotEmpty() } ?: profile?.testError
    val latency = latencyText(shownLatency, shownError, testState.running)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
    ) {
        // The official status row owns the end widget (the rotating indicator while switching), so the
        // start/stop circle sits in a row beside it: state / node / latency on the left, the 56dp
        // Play/Pause circle on the right, the whole card body still tests latency.
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusSwitchingPreference(
                modifier = Modifier.weight(1f),
                title = serviceStateLabel(state),
                summary = latency,
                switching = switching,
                cardListPosition = CardListPosition.Full,
                onClick = onTap,
                // The selected node under the state title: long subscription names run as the official marquee.
                bottomAction = if (title.isNotBlank()) {
                    {
                        MarqueeText(
                            text = title,
                            style = COUITheme.textStyles.bodyS,
                            color = colors.labelSecondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    null
                },
            )
            IconButton(
                onClick = { actionMenu = true },
                enabled = state == BaseService.State.Connected,
            ) {
                Icon(
                    imageVector = COUIIcons.More,
                    contentDescription = null,
                )
            }
            Surface(
                onClick = { if (state.canStop) ServiceBridge.stop() else onStartRequest() },
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                color = if (state.canStop) colors.error else colors.primary,
                contentColor = if (state.canStop) colors.onError else colors.onPrimary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.canStop) COUIIcons.Pause else COUIIcons.Play,
                        contentDescription = stringResource(
                            if (state.canStop) R.string.disconnect else R.string.connect,
                        ),
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
        if (actionMenu) {
            CouiChoiceDialog(
                show = true,
                title = serviceStateLabel(state),
                items = listOf(
                    stringResource(R.string.service_check_current),
                    stringResource(R.string.reset_connections),
                ),
                onPick = { index ->
                    actionMenu = false
                    when (index) {
                        0 -> when {
                            noServiceChecksEnabled() -> {
                                Toast.makeText(context, R.string.service_check_none_selected, Toast.LENGTH_SHORT)
                                    .show()
                                onOpenServiceChecks()
                            }
                            TestSessionClient.startCurrent(TestSpec.KIND_SERVICE) -> onOpenTestPanel()
                            else -> Toast.makeText(context, R.string.test_panel_failure_busy, Toast.LENGTH_SHORT)
                                .show()
                        }
                        1 -> ServiceBridge.resetConnections()
                    }
                },
                onDismiss = { actionMenu = false },
            )
        }
    }
}

/** The tools card: the logs / dashboard / diagnostics entries in one row of three. */
@Composable
fun HomeToolsGrid(onTools: (ToolTarget) -> Unit, modifier: Modifier = Modifier) {
    val cells = listOf(
        ToolCell(R.string.menu_log, COUIIcons.Notes, ToolTarget.Logs),
        ToolCell(R.string.menu_dashboard, COUIIcons.GridView, ToolTarget.Dashboard),
        ToolCell(R.string.settings_diagnostics, COUIIcons.Info, ToolTarget.Diagnostics),
        ToolCell(R.string.core_groups, COUIIcons.Layers, ToolTarget.CoreGroups),
    )
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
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
    val colors = COUITheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        contentColor = colors.labelPrimary,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(imageVector = cell.icon, contentDescription = null, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(cell.labelRes),
                style = COUITheme.textStyles.bodyS,
                maxLines = 1,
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
