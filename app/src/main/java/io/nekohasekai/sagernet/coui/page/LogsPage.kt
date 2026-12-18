package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.matsuri.utils.CoreLog
import io.nekohasekai.sagernet.matsuri.utils.LogExport
import io.nekohasekai.sagernet.matsuri.utils.SendLog
import io.nekohasekai.sagernet.R
import java.io.RandomAccessFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The log browser: a live tail of core.log with level filter chips, monospace lines coloured by level,
 * auto-scroll to the newest while the reader is at the bottom, share/export and a confirmed clear action.
 */
@Composable
fun LogsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var filter by remember { mutableIntStateOf(0) } // 0 all 1 info 2 warn 3 error
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val read = withContext(Dispatchers.IO) { readTail() }
                lines = read
                delay(1000)
            }
        }
    }
    val shown = remember(lines, filter) {
        lines.mapIndexedNotNull { index, line ->
            val level = levelOf(line)
            if (level >= filter) LogLine(line, level, index) else null
        }
    }
    LaunchedEffect(shown) {
        if (shown.isEmpty()) return@LaunchedEffect
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
        val nearBottom = info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 2
        if (nearBottom) listState.animateScrollToItem(shown.size)
    }

    CouiPage(
        title = stringResource(R.string.menu_log),
        modifier = modifier,
        onBack = onBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        listState = listState,
        snackbarHostState = snackbar,
        actions = {
            TextButton(
                text = stringResource(R.string.log_share),
                onClick = {
                    if (!exporting) {
                        exporting = true
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) {
                                    LogExport.build(
                                        context,
                                        redact = DataStore.logExportRedact,
                                        hideDestinations = false,
                                    )
                                }
                                SendLog.share(context, file, context.getString(R.string.log_share))
                            } catch (e: Exception) {
                                Logs.w("log export: ${e.readableMessage}")
                                snackbar.showSnackbar(
                                    context.getString(R.string.log_export_failed, e.readableMessage)
                                )
                            } finally {
                                exporting = false
                            }
                        }
                    }
                },
            )
            TextButton(
                text = stringResource(R.string.logcat_clear),
                onClick = { confirmClear = true },
            )
        },
        overlays = {
            if (confirmClear) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.menu_log),
                    summary = stringResource(R.string.logcat_clear),
                    confirmText = stringResource(R.string.logcat_clear),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        CoreLog.clear()
                        lines = emptyList()
                        confirmClear = false
                    },
                    onDismiss = { confirmClear = false },
                )
            }
        },
    ) {
        item(key = "filters") {
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    stringResource(R.string.logcat_filter_all),
                    stringResource(R.string.logcat_filter_info),
                    stringResource(R.string.logcat_filter_warn),
                    stringResource(R.string.logcat_filter_error),
                ).forEachIndexed { i, label ->
                    Chip(
                        selected = filter == i,
                        onClick = { filter = i },
                        label = label,
                        // 2.2.0 briefly gave ordinary chips the chip-tab glass; upstream reverted it,
                        // so keep the plain COUIChip fill.
                        materialEffect = false,
                    )
                }
            }
        }
        if (shown.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = stringResource(
                        if (lines.isEmpty()) R.string.zz_ui_no_logs else R.string.coui_no_results,
                    ),
                )
            }
        } else {
            itemsIndexed(shown, key = { _, line -> "log-${line.sourceIndex}" }) { _, line ->
                val color = when (line.level) {
                    3 -> COUITheme.colorScheme.error
                    2 -> COUITheme.colorScheme.orange
                    else -> COUITheme.colorScheme.labelSecondary
                }
                Text(
                    text = line.text,
                    style = COUITheme.textStyles.caption.copy(fontFamily = FontFamily.Monospace),
                    color = color,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.dp),
                )
            }
        }
    }
}

private val logLevelPrefix = Regex("""^\d{4}/\d{2}/\d{2} \d{2}:\d{2}:\d{2}\s+\[([^\]]+)]""")

/** One displayed log line with its level resolved once (not per recomposition). */
private class LogLine(val text: String, val level: Int, val sourceIndex: Int)

/** 0 debug/trace, 1 info, 2 warn, 3 error/fatal/panic. Reads the bracketed level at the head of the line. */
private fun levelOf(line: String): Int {
    val level = logLevelPrefix.find(line)?.groupValues?.get(1)?.lowercase()
        ?: line.take(64).lowercase()
    return when {
        "fatal" in level || "panic" in level || "error" in level -> 3
        "warn" in level -> 2
        "info" in level -> 1
        else -> 0
    }
}

private fun readTail(): List<String> = try {
    val file = CoreLog.file
    if (!file.exists()) emptyList()
    else RandomAccessFile(file, "r").use { raf ->
        val len = raf.length()
        val start = maxOf(0L, len - 256 * 1024)
        raf.seek(start)
        val bytes = ByteArray((len - start).toInt())
        raf.readFully(bytes)
        val text = String(bytes, Charsets.UTF_8)
        // When the tail starts inside a line, drop that partial first line instead of showing mojibake.
        val body = if (start > 0L) text.substringAfter('\n', "") else text
        body.removePrefix("\uFEFF").split('\n').filter { it.isNotBlank() }.takeLast(2000)
    }
} catch (_: Exception) {
    emptyList()
}
