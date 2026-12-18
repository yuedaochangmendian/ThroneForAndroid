package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.aidl.LiveStatsBatch
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.bg.LiveStatsRecorder
import io.nekohasekai.sagernet.coui.state.rememberSpeed
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.R
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

private const val MAX_LIVE_POINTS = 120

/** One recorded live-stats point: all [LiveStatsBatch] fields plus its elapsedRealtime timestamp. */
private data class LivePoint(
    val time: Long,
    val proxyDown: Float,
    val proxyUp: Float,
    val directDown: Float,
    val directUp: Float,
    val cpu: Float,
    val memory: Float,
    val connections: Float,
)

/**
 * The one polling loop behind both the compact home card and the full graphs page. Subscribers are
 * lifecycle/visibility gated by [LivePollingEffect]; the last state is kept while nobody polls so
 * an inactive page does not drop its readout to zero.
 */
private object LiveGraphsHub {
    var speed by mutableStateOf(SpeedDisplayData())
        private set
    var points by mutableStateOf<List<LivePoint>>(emptyList())
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var subscribers = 0
    private var running: Job? = null
    private var session = 0L
    private var serial = 0L

    fun subscribe() {
        subscribers++
        if (subscribers == 1) start()
    }

    fun unsubscribe() {
        if (subscribers <= 0) return
        subscribers--
        if (subscribers == 0) stop()
    }

    private fun start() {
        if (running?.isActive == true) return
        running = scope.launch {
            launch {
                ServiceBridge.speed.collect { speed = it }
            }
            launch {
                while (true) {
                    val requestSession = session
                    val requestSerial = serial
                    val batch = withContext(Dispatchers.IO) {
                        runCatching { ServiceBridge.liveStats(requestSession, requestSerial) }.getOrNull()
                            ?: runCatching { LiveStatsRecorder.batch(requestSession, requestSerial) }.getOrNull()
                    }
                    if (batch != null) ingest(batch)
                    delay(1000)
                }
            }
        }
    }

    private fun stop() {
        running?.cancel()
        running = null
    }

    private fun ingest(batch: LiveStatsBatch) {
        var current = points
        // A new service process (session changed) restarts the lines; the same session's batch
        // holds only the points after the last serial, so they append to the running window.
        if (batch.session != session) {
            current = emptyList()
            session = batch.session
        }
        // Both arrays come over AIDL: tolerate a truncated/short values array. NaN fields are kept:
        // a stopped core pushes an all-NaN point that breaks the lines.
        val count = minOf(batch.times.size, batch.values.size / LiveStatsBatch.FIELDS)
        if (count > 0) {
            val added = ArrayList<LivePoint>(count)
            for (i in 0 until count) {
                val base = i * LiveStatsBatch.FIELDS
                added += LivePoint(
                    time = batch.times[i],
                    proxyDown = batch.values[base + LiveStatsBatch.PROXY_DOWN],
                    proxyUp = batch.values[base + LiveStatsBatch.PROXY_UP],
                    directDown = batch.values[base + LiveStatsBatch.DIRECT_DOWN],
                    directUp = batch.values[base + LiveStatsBatch.DIRECT_UP],
                    cpu = batch.values[base + LiveStatsBatch.CPU],
                    memory = batch.values[base + LiveStatsBatch.MEMORY],
                    connections = batch.values[base + LiveStatsBatch.CONNECTIONS],
                )
            }
            current = (current + added).takeLast(MAX_LIVE_POINTS)
        }
        if (current !== points) points = current
        serial = batch.serial
    }
}

/**
 * Subscribes the shared poller while the page is active and the lifecycle is resumed. Both the
 * compact home card and the full graphs page use it, so only one polling loop ever runs.
 */
@Composable
private fun LivePollingEffect(active: Boolean) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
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
    DisposableEffect(polling) {
        if (polling) LiveGraphsHub.subscribe()
        onDispose { if (polling) LiveGraphsHub.unsubscribe() }
    }
}

/**
 * Live traffic graphs: the running core's up/down rate sparklines from LiveStatsRecorder, the
 * direct traffic, the core process CPU/RAM/connections histories, plus the session totals.
 * Canvas-drawn (COUI has no chart component). The home tab embeds the same [GraphsContent] in a
 * fixed-height card and this page is the detail view.
 */
@Composable
fun GraphsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val speed = rememberSpeed()
    // Keep the history filling even if the proxy chart item scrolls out of the lazy list.
    LivePollingEffect(active = true)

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
        item(key = "direct") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                DirectTrafficContent(Modifier.fillMaxWidth().padding(16.dp))
            }
        }
        item(key = "totals") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "totals-row") {
                        BasicComponent(
                            title = stringResource(R.string.zz_live_graph_total_up, formatBytes(speed.txTotal)),
                            summary = stringResource(R.string.zz_live_graph_total_down, formatBytes(speed.rxTotal)),
                        )
                    }
                }
            }
        }
        item(key = "core") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CoreProcessContent(Modifier.fillMaxWidth().padding(16.dp))
            }
        }
    }
}

/**
 * The live proxy sparkline with the current rates on top: the home card ([compact] = true) and
 * the graphs page share it. The caller bounds the height through [modifier]; the chart fills what
 * the header leaves over.
 */
@Composable
fun GraphsContent(modifier: Modifier = Modifier, compact: Boolean = false, active: Boolean = true) {
    // A precomposed offscreen tab keeps its composition but must not poll or follow the live
    // speed flow until it is the visible tab again. The shared hub keeps the last displayed speed
    // and series so an offscreen/inactive tab never drops its readout to zero.
    LivePollingEffect(active)
    val speed = LiveGraphsHub.speed
    val points = LiveGraphsHub.points
    val colors = COUITheme.colorScheme
    val rateStyle = (if (compact) COUITheme.textStyles.bodyS else COUITheme.textStyles.bodyM)
        .copy(fontWeight = FontWeight.SemiBold)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.zz_live_graph_rate_up, formatRate(speed.txRateProxy)),
                style = rateStyle,
                color = colors.labelPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.zz_live_graph_rate_down, formatRate(speed.rxRateProxy)),
                style = rateStyle,
                color = colors.labelPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            // Session totals sit on the right: muted and one step smaller than the current rates, in
            // the compact home card as well as on the graphs page.
            Text(
                text = stringResource(
                    R.string.zz_live_graph_totals,
                    formatBytes(speed.txTotal),
                    formatBytes(speed.rxTotal),
                ),
                style = COUITheme.textStyles.caption,
                color = colors.labelSecondary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(8.dp))
        val hasTraffic = points.any { it.proxyDown.isFinite() || it.proxyUp.isFinite() }
        if (hasTraffic) {
            Sparkline(
                points = points,
                series = listOf(
                    SparkSeries(colors.primary) { it.proxyDown },
                    SparkSeries(colors.orange) { it.proxyUp },
                ),
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            GraphPlaceholder(compact = compact, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** Direct traffic: the current direct up/down rates and its sparkline. */
@Composable
private fun DirectTrafficContent(modifier: Modifier = Modifier) {
    val speed = LiveGraphsHub.speed
    val points = LiveGraphsHub.points
    val colors = COUITheme.colorScheme
    val rateStyle = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.live_graph_direct),
                style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.zz_live_graph_rate_up, formatRate(speed.txRateDirect)),
                style = rateStyle,
                color = colors.labelPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.zz_live_graph_rate_down, formatRate(speed.rxRateDirect)),
                style = rateStyle,
                color = colors.labelPrimary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(8.dp))
        val hasDirect = points.any { it.directDown.isFinite() || it.directUp.isFinite() }
        if (hasDirect) {
            Sparkline(
                points = points,
                series = listOf(
                    SparkSeries(colors.primary) { it.directDown },
                    SparkSeries(colors.orange) { it.directUp },
                ),
                modifier = Modifier.fillMaxWidth().height(120.dp),
            )
        } else {
            GraphPlaceholder(compact = false, modifier = Modifier.fillMaxWidth().height(120.dp))
        }
    }
}

/** The core process: CPU, RAM and connection count with their current values and sparklines. */
@Composable
private fun CoreProcessContent(modifier: Modifier = Modifier) {
    val points = LiveGraphsHub.points
    val colors = COUITheme.colorScheme
    val latest = points.lastOrNull()
    Column(modifier) {
        Text(
            text = stringResource(R.string.live_graph_core_title),
            style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold),
            color = colors.labelPrimary,
            maxLines = 1,
        )
        val hasCore = points.any {
            it.cpu.isFinite() || it.memory.isFinite() || it.connections.isFinite()
        }
        if (hasCore) {
            Spacer(Modifier.height(4.dp))
            CoreMetric(
                label = stringResource(R.string.live_graph_cpu),
                value = formatCpu(latest?.cpu) ?: stringResource(R.string.zz_ui_dash),
                points = points,
                field = { it.cpu },
                color = colors.green,
                modifier = Modifier.padding(top = 8.dp),
            )
            CoreMetric(
                label = stringResource(R.string.live_graph_ram),
                value = formatMemory(latest?.memory) ?: stringResource(R.string.zz_ui_dash),
                points = points,
                field = { it.memory },
                color = colors.blue,
                modifier = Modifier.padding(top = 12.dp),
            )
            CoreMetric(
                label = stringResource(R.string.live_graph_connections),
                value = formatConnections(latest?.connections) ?: stringResource(R.string.zz_ui_dash),
                points = points,
                field = { it.connections },
                color = colors.violet,
                modifier = Modifier.padding(top = 12.dp),
            )
        } else {
            Spacer(Modifier.height(8.dp))
            GraphPlaceholder(compact = false, modifier = Modifier.fillMaxWidth().height(120.dp))
        }
    }
}

@Composable
private fun CoreMetric(
    label: String,
    value: String,
    points: List<LivePoint>,
    field: (LivePoint) -> Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val colors = COUITheme.colorScheme
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = COUITheme.textStyles.bodyS,
                color = colors.labelSecondary,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = value,
                style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelPrimary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(2.dp))
        if (points.any { field(it).isFinite() }) {
            Sparkline(
                points = points,
                series = listOf(SparkSeries(color, field)),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.zz_ui_dash),
                    style = COUITheme.textStyles.caption,
                    color = colors.labelSecondary,
                )
            }
        }
    }
}

@Composable
private fun GraphPlaceholder(compact: Boolean, modifier: Modifier = Modifier) {
    val colors = COUITheme.colorScheme
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.live_graph_waiting),
                style = if (compact) COUITheme.textStyles.caption else COUITheme.textStyles.bodyS,
                color = colors.labelSecondary,
                textAlign = TextAlign.Center,
            )
            if (!compact) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.live_graph_waiting_body),
                    style = COUITheme.textStyles.caption,
                    color = colors.labelSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private class SparkSeries(val color: Color, val value: (LivePoint) -> Float)

/**
 * A multi-series sparkline: each [SparkSeries] is drawn in its colour, non-finite values break
 * the line, and only finite values take part in the shared vertical scale.
 */
@Composable
private fun Sparkline(
    points: List<LivePoint>,
    series: List<SparkSeries>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (points.size < 2 || size.width <= 0f || size.height <= 0f) return@Canvas
        var max = 0f
        for (s in series) {
            for (p in points) {
                val v = s.value(p)
                if (v.isFinite() && v > max) max = v
            }
        }
        if (max <= 0f) max = 1f
        val w = size.width
        val h = size.height
        val last = (points.size - 1).toFloat()
        for (s in series) {
            val path = Path()
            var drawing = false
            points.forEachIndexed { i, p ->
                val v = s.value(p)
                if (!v.isFinite()) {
                    drawing = false
                } else {
                    val x = w * i / last
                    val y = h - (v / max).coerceIn(0f, 1f) * h
                    if (drawing) {
                        path.lineTo(x, y)
                    } else {
                        path.moveTo(x, y)
                        drawing = true
                    }
                }
            }
            drawPath(path, s.color, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

private fun formatCpu(value: Float?): String? =
    if (value == null || !value.isFinite()) null else String.format(Locale.US, "%.1f%%", value.toDouble())

private fun formatMemory(value: Float?): String? =
    if (value == null || !value.isFinite()) null else formatBytes(value.roundToLong())

private fun formatConnections(value: Float?): String? =
    if (value == null || !value.isFinite()) null else value.roundToInt().toString()
