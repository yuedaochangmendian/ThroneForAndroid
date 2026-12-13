package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.aidl.LiveStatsBatch
import io.nekohasekai.sagernet.bg.LiveStatsRecorder
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay

/**
 * Live traffic graphs: the running core's up/down rate sparklines from LiveStatsRecorder, plus the
 * session totals. Canvas-drawn (COUI has no chart component).
 */
@Composable
fun GraphsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val speed = rememberSpeed()
    var series by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }

    LaunchedEffect(Unit) {
        var session = 0L
        var serial = 0L
        while (true) {
            val batch = ServiceBridge.liveStats(session, serial) ?: LiveStatsRecorder.batch(session, serial)
            session = batch.session
            serial = batch.serial
            val points = ArrayList<Pair<Float, Float>>()
            for (i in batch.times.indices) {
                val down = batch.values[i * LiveStatsBatch.FIELDS + LiveStatsBatch.PROXY_DOWN]
                val up = batch.values[i * LiveStatsBatch.FIELDS + LiveStatsBatch.PROXY_UP]
                if (!down.isNaN() && !up.isNaN()) points += down to up
            }
            series = points.takeLast(120)
            delay(1000)
        }
    }

    CouiPage(
        title = stringResource(R.string.live_graphs),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
    ) {
        item(key = "cat-rate") { PreferenceCategory(title = stringResource(R.string.live_graphs)) }
        item(key = "rate") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "now") {
                        io.github.suqi8.coui.kmp.basic.BasicComponent(
                            title = "↑ ${formatRate(speed.txRateProxy)}   ↓ ${formatRate(speed.rxRateProxy)}",
                            summary = "Σ ↑ ${formatBytes(speed.txTotal)}   ↓ ${formatBytes(speed.rxTotal)}",
                        )
                    }
                    item(key = "chart") {
                        Sparkline(
                            points = series,
                            modifier = Modifier.fillMaxWidth().height(160.dp).padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Sparkline(points: List<Pair<Float, Float>>, modifier: Modifier = Modifier) {
    val downColor = COUITheme.colorScheme.primary
    val upColor = COUITheme.colorScheme.orange
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val max = (points.maxOf { maxOf(it.first, it.second) }).coerceAtLeast(1f)
        val w = size.width
        val h = size.height
        fun path(sel: (Pair<Float, Float>) -> Float): Path {
            val p = Path()
            points.forEachIndexed { i, pt ->
                val x = w * i / (points.size - 1)
                val y = h - (sel(pt) / max) * h
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            return p
        }
        drawPath(path { it.first }, downColor, style = Stroke(width = 3f))
        drawPath(path { it.second }, upColor, style = Stroke(width = 3f))
    }
}
