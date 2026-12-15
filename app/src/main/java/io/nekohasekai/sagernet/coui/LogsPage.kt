package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.Chip
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.KitColors
import io.nekohasekai.sagernet.coui.kit.KitIcons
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
    val errorColor = KitColors.destructive()
    val warnColor = KitColors.warning()
    val logColor = CouiTheme.colorScheme.onSurfaceVariant
    val logStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)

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
            Button(
                onClick = { CoreLog.clear(); lines = emptyList() },
                style = CouiButtonStyle.Transparent,
            ) {
                Text(text = stringResource(R.string.logcat_clear), kind = CouiTextKind.Button)
            }
        },
    ) { scope ->
        LazyColumn(
            state = listState,
            modifier = Modifier.couiPageScroll(scope),
            contentPadding = scope.contentPadding,
        ) {
            item(key = "filters") {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                        EmptyState(
                            icon = KitIcons.Logs,
                            title = stringResource(R.string.coui_logs_empty),
                        )
                    }
                }
            }
            itemsIndexed(shown, key = { index, line -> "$index-${line.hashCode()}" }) { _, line ->
                val level = levelOf(line)
                val color = when (level) {
                    3 -> errorColor
                    2 -> warnColor
                    else -> logColor
                }
                BasicText(
                    text = line,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.dp),
                    style = logStyle,
                    color = { color },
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
