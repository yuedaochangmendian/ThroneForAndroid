package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.MindMap
import io.github.suqi8.coui.kmp.icon.extended.Notes
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.bg.BaseService

/** The home status card: the connection switch, the selected profile, and the start / stop action. */
@Composable
fun HomeStatusCard(
    state: BaseService.State,
    profileName: String?,
    groupName: String?,
    onStartRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
        CardListGroup {
            item(key = "conn-switch") {
                SwitchPreference(
                    checked = state.canStop,
                    onCheckedChange = { on ->
                        if (on) onStartRequest() else ServiceBridge.stop()
                    },
                    title = stringResource(stateLabel(state)),
                    summary = profileName ?: groupName.orEmpty(),
                )
            }
            item(key = "conn-action") {
                BasicComponent(
                    title = stringResource(if (state.canStop) R.string.disconnect else R.string.connect),
                    onClick = { if (state.canStop) ServiceBridge.stop() else onStartRequest() },
                )
            }
        }
    }
}

/** The speed / traffic overview card: live rates and the session totals. */
@Composable
fun HomeSpeedCard(speed: SpeedDisplayData, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
        CardListGroup {
            item(key = "speed-up") {
                BasicComponent(
                    title = stringResource(R.string.shell_upload),
                    summary = "↑ ${formatRate(speed.txRateProxy)} · ${formatBytes(speed.txTotal)}",
                )
            }
            item(key = "speed-down") {
                BasicComponent(
                    title = stringResource(R.string.shell_download),
                    summary = "↓ ${formatRate(speed.rxRateProxy)} · ${formatBytes(speed.rxTotal)}",
                )
            }
        }
    }
}

/** The tools card: a 2x2 grid of the live graphs / logs / dashboard / diagnostics entries. */
@Composable
fun HomeToolsGrid(onTools: (ToolTarget) -> Unit, modifier: Modifier = Modifier) {
    val cells = listOf(
        ToolCell(R.string.live_graphs, COUIIcons.MindMap, ToolTarget.Graphs),
        ToolCell(R.string.menu_log, COUIIcons.Notes, ToolTarget.Logs),
        ToolCell(R.string.menu_dashboard, COUIIcons.GridView, ToolTarget.Dashboard),
        ToolCell(R.string.settings_diagnostics, COUIIcons.Info, ToolTarget.Diagnostics),
    )
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
        Column(Modifier.padding(8.dp)) {
            cells.chunked(2).forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { cell ->
                        ToolCellItem(cell = cell, modifier = Modifier.weight(1f), onClick = { onTools(cell.target) })
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                if (rowIndex == 0) Spacer(Modifier.height(8.dp))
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
                fontSize = 13.sp,
                maxLines = 1,
            )
        }
    }
}

private fun stateLabel(state: BaseService.State): Int = when (state) {
    BaseService.State.Connected -> R.string.vpn_connected
    BaseService.State.Connecting -> R.string.connecting
    BaseService.State.Stopping -> R.string.disconnect
    else -> R.string.not_connected
}
