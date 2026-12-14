package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Notes
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R

/**
 * The home live-graph card: the same sparkline the graphs page draws, at a fixed height. Tapping it
 * opens the full graphs page (the card is a preview, not a second chart implementation).
 */
@Composable
fun HomeGraphCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onOpen,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp)
            .height(200.dp),
    ) {
        GraphsContent(compact = true, modifier = Modifier.fillMaxSize())
    }
}

/** The tools card: the logs / dashboard / diagnostics entries in one row of three. */
@Composable
fun HomeToolsGrid(onTools: (ToolTarget) -> Unit, modifier: Modifier = Modifier) {
    val cells = listOf(
        ToolCell(R.string.menu_log, COUIIcons.Notes, ToolTarget.Logs),
        ToolCell(R.string.menu_dashboard, COUIIcons.GridView, ToolTarget.Dashboard),
        ToolCell(R.string.settings_diagnostics, COUIIcons.Info, ToolTarget.Diagnostics),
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
