package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.rememberCouiTextStyle
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.aidl.LiveStatsBatch
import io.nekohasekai.sagernet.bg.LiveStatsRecorder
import io.nekohasekai.sagernet.coui.kit.BasicComponent
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.KitColors
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import kotlinx.coroutines.delay

/**
 * Live traffic graphs: the running core's up/down rate sparklines from LiveStatsRecorder, plus the
 * session totals. Canvas-drawn (COUI has no chart component). The home tab embeds the same
 * [GraphsContent] in a compact card and this page is the detail view.
 */
@Composable
fun GraphsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val speed = rememberSpeed()

    CouiPage(
        title = stringResource(R.string.live_graphs),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
    ) {
        item(key = "cat-rate") { PreferenceCategory(title = stringResource(R.string.live_graphs)) }
        item(key = "chart") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                GraphsContent(
                    compact = false,
                    modifier = Modifier.fillMaxWidth().height(260.dp).padding(16.dp),
                )
            }
        }
        item(key = "totals") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "totals-row") {
                        BasicComponent(
                            title = "Σ ↑ ${formatBytes(speed.txTotal)}",
                            summary = "Σ ↓ ${formatBytes(speed.rxTotal)}",
                        )
                    }
                }
            }
        }
    }
}

/**
 * The live sparkline with the current rates on top: the home card ([compact] = true) and the graphs
 * page share it. The caller bounds the height through [modifier]; the chart fills what the header
 * leaves over.
 */
@Composable
fun GraphsContent(compact: Boolean = false, modifier: Modifier = Modifier) {
    val speed = rememberSpeed()
    var series by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }

    LaunchedEffect(Unit) {
        var session = 0L
        var serial = 0L
        while (true) {
            val batch = ServiceBridge.liveStats(session, serial) ?: LiveStatsRecorder.batch(session, serial)
            // A new service process (session changed) restarts the line; the same session's batch
            // holds only the points after the last serial, so they append to the running window.
            if (batch.session != session) series = emptyList()
            session = batch.session
            serial = batch.serial
            val points = ArrayList<Pair<Float, Float>>()
            for (i in batch.times.indices) {
                val down = batch.values[i * LiveStatsBatch.FIELDS + LiveStatsBatch.PROXY_DOWN]
                val up = batch.values[i * LiveStatsBatch.FIELDS + LiveStatsBatch.PROXY_UP]
                if (!down.isNaN() && !up.isNaN()) points += down to up
            }
            if (points.isNotEmpty()) series = (series + points).takeLast(120)
            delay(1000)
        }
    }

    val colors = CouiPageDefaults.themeColors()
    val rateStyle = rememberCouiTextStyle(CouiTextKind.ItemTitle).copy(
        fontSize = if (compact) 14.sp else 15.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val totalStyle = rememberCouiTextStyle(CouiTextKind.ItemSummary).copy(
        fontSize = if (compact) 11.sp else 12.sp,
    )
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                text = "↑ ${formatRate(speed.txRateProxy)}",
                style = rateStyle,
                color = { colors.title },
                maxLines = 1,
            )
            Spacer(Modifier.width(10.dp))
            BasicText(
                text = "↓ ${formatRate(speed.rxRateProxy)}",
                style = rateStyle,
                color = { colors.title },
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            // Session totals sit on the right: muted and one step smaller than the current rates, in
            // the compact home card as well as on the graphs page.
            BasicText(
                text = "Σ ↑ ${formatBytes(speed.txTotal)}  ↓ ${formatBytes(speed.rxTotal)}",
                style = totalStyle,
                color = { colors.summary },
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(8.dp))
        Sparkline(points = series, modifier = Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun Sparkline(points: List<Pair<Float, Float>>, modifier: Modifier = Modifier) {
    val colors = CouiPageDefaults.themeColors()
    val downColor = colors.accent
    val upColor = KitColors.warning()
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
