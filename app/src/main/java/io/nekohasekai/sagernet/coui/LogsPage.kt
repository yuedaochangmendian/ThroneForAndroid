package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.nekohasekai.sagernet.R
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import moe.matsuri.nb4a.utils.CoreLog
import java.io.RandomAccessFile

/**
 * The log browser: a live tail of core.log with level filter chips, monospace lines coloured by level,
 * auto-scroll to the newest, and clear / export actions.
 */
@Composable
fun LogsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var filter by remember { mutableStateOf(0) } // 0 all 1 info 2 warn 3 error
    var follow by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        while (true) {
            val read = withContext(Dispatchers.IO) { readTail() }
            lines = read
            delay(1000)
        }
    }
    val shown = remember(lines, filter) {
        when (filter) {
            1 -> lines.filter { levelOf(it) >= 1 }
            2 -> lines.filter { levelOf(it) >= 2 }
            3 -> lines.filter { levelOf(it) >= 3 }
            else -> lines
        }
    }
    LaunchedEffect(shown.size, follow) {
        if (follow && shown.isNotEmpty()) listState.animateScrollToItem(shown.size - 1)
    }

    CouiPageScaffold(
        title = stringResource(R.string.menu_log),
        modifier = modifier,
        onBack = onBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        actions = {
            io.github.suqi8.coui.kmp.basic.TextButton(
                text = stringResource(R.string.logcat_clear),
                onClick = { CoreLog.clear(); lines = emptyList() },
            )
        },
    ) { scope ->
        LazyColumn(
            state = listState,
            modifier = Modifier.couiPageScroll(scope),
            contentPadding = scope.contentPadding,
        ) {
            item(key = "filters") {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        stringResource(R.string.logcat_filter_all),
                        stringResource(R.string.logcat_filter_info),
                        stringResource(R.string.logcat_filter_warn),
                        stringResource(R.string.logcat_filter_error),
                    ).forEachIndexed { i, label ->
                        Chip(selected = filter == i, onClick = { filter = i }, label = label)
                    }
                }
            }
            items(shown, key = { it.hashCode().toString() + shown.indexOf(it) }) { line ->
                val level = levelOf(line)
                val color = when (level) {
                    3 -> COUITheme.colorScheme.error
                    2 -> COUITheme.colorScheme.orange
                    else -> COUITheme.colorScheme.labelSecondary
                }
                Text(
                    text = line,
                    color = color,
                    fontSize = 11.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/** 0 debug/trace, 1 info, 2 warn, 3 error/fatal/panic. */
private fun levelOf(line: String): Int {
    val u = line.uppercase()
    return when {
        "ERROR" in u || "FATAL" in u || "PANIC" in u -> 3
        "WARN" in u -> 2
        "INFO" in u -> 1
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
        String(bytes, Charsets.UTF_8).split('\n').filter { it.isNotBlank() }.takeLast(2000)
    }
} catch (_: Exception) {
    emptyList()
}
