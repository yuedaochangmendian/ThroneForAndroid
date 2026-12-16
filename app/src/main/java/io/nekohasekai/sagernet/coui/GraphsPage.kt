package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.aidl.LiveStatsBatch
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.bg.LiveStatsRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Live traffic graphs: the running core's up/down rate sparklines from LiveStatsRecorder, plus the
 * session totals. Canvas-drawn (COUI has no chart component). The home tab embeds the same
 * [GraphsContent] in a fixed-height card and this page is the detail view.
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
fun GraphsContent(modifier: Modifier = Modifier, compact: Boolean = false, active: Boolean = true) {
    // A precomposed offscreen tab keeps its composition but must not poll or follow the live
    // speed flow until it is the visible tab again. Keep the last displayed speed and series so an
    // offscreen/inactive tab never drops its readout to zero.
    var speed by remember { mutableStateOf(SpeedDisplayData()) }
    var series by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var session by remember { mutableLongStateOf(0L) }
    var serial by remember { mutableLongStateOf(0L) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val polling = active && resumed

    LaunchedEffect(polling) {
        if (!polling) return@LaunchedEffect
        ServiceBridge.speed.collect { speed = it }
    }

    LaunchedEffect(polling) {
        if (!polling) return@LaunchedEffect
        while (true) {
            val requestSession = session
            val requestSerial = serial
            val batch = withContext(Dispatchers.IO) {
                runCatching { ServiceBridge.liveStats(requestSession, requestSerial) }.getOrNull()
                    ?: runCatching { LiveStatsRecorder.batch(requestSession, requestSerial) }.getOrNull()
            }
            if (batch != null) {
                // A new service process (session changed) restarts the line; the same session's batch
                // holds only the points after the last serial, so they append to the running window.
                if (batch.session != session) {
                    series = emptyList()
                    session = batch.session
                }
                // Both arrays come over AIDL: tolerate a truncated/short values array.
                val count = minOf(batch.times.size, batch.values.size / LiveStatsBatch.FIELDS)
                if (count > 0) {
                    val points = ArrayList<Pair<Float, Float>>(count)
                    for (i in 0 until count) {
                        val down = batch.values[i * LiveStatsBatch.FIELDS + LiveStatsBatch.PROXY_DOWN]
                        val up = batch.values[i * LiveStatsBatch.FIELDS + LiveStatsBatch.PROXY_UP]
                        if (!down.isNaN() && !up.isNaN()) points += down to up
                    }
                    if (points.isNotEmpty()) series = (series + points).takeLast(120)
                }
                serial = batch.serial
            }
            delay(1000)
        }
    }

    val colors = COUITheme.colorScheme
    val rateStyle = (if (compact) COUITheme.textStyles.bodyS else COUITheme.textStyles.bodyM)
        .copy(fontWeight = FontWeight.SemiBold)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "↑ ${formatRate(speed.txRateProxy)}",
                style = rateStyle,
                color = colors.labelPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "↓ ${formatRate(speed.rxRateProxy)}",
                style = rateStyle,
                color = colors.labelPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            // Session totals sit on the right: muted and one step smaller than the current rates, in
            // the compact home card as well as on the graphs page.
            Text(
                text = "Σ ↑ ${formatBytes(speed.txTotal)}  ↓ ${formatBytes(speed.rxTotal)}",
                style = COUITheme.textStyles.caption,
                color = colors.labelSecondary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(8.dp))
        Sparkline(points = series, modifier = Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun Sparkline(points: List<Pair<Float, Float>>, modifier: Modifier = Modifier) {
    val downColor = COUITheme.colorScheme.primary
    val upColor = COUITheme.colorScheme.orange
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val max = points.maxOf { maxOf(it.first, it.second) }.coerceAtLeast(1f)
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
