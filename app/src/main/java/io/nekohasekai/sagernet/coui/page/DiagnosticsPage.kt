package io.nekohasekai.sagernet.coui.page

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.settings.DiagnosticsCapture
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Diagnostics: capture a performance profile of the core process (contention / trace / logs) and share the zip.
 * The capture belongs to [DiagnosticsCapture], which outlives this page, so the rows follow its state: leaving
 * and coming back shows the running capture (and its Stop) instead of offering a second Start.
 */
@Composable
fun DiagnosticsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var contention by rememberSaveable { mutableStateOf(DiagnosticsCapture.options.contention) }
    var trace by rememberSaveable { mutableStateOf(DiagnosticsCapture.options.trace) }
    var includeLogs by rememberSaveable { mutableStateOf(DiagnosticsCapture.options.includeLogs) }
    // The capture reports through its listeners; the tick keeps the countdown moving while it runs.
    // Every read of the capture's plain fields goes through this revision: they are not snapshot state,
    // so a composition that did not read the revision would never see them change.
    var revision by remember { mutableIntStateOf(0) }
    var lastInfo by remember { mutableStateOf<Pair<File, Long>?>(null) }
    DisposableEffect(Unit) {
        val listener: () -> Unit = { revision++ }
        DiagnosticsCapture.addListener(listener)
        onDispose { DiagnosticsCapture.removeListener(listener) }
    }
    val capturing = remember(revision) { DiagnosticsCapture.capturing }
    LaunchedEffect(capturing) {
        while (capturing) {
            delay(250)
            revision++
        }
    }
    // The result file is checked and measured off the main thread (composition must not touch the disk).
    LaunchedEffect(revision, capturing) {
        if (capturing) return@LaunchedEffect
        lastInfo = withContext(Dispatchers.IO) {
            runCatching {
                val file = DiagnosticsCapture.lastFile
                if (file != null && file.isFile) file to file.length() else null
            }.getOrNull()
        }
    }

    CouiPage(
        title = stringResource(R.string.settings_diagnostics),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.settings_diagnostics)) }
        item(key = "opts") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "intro") {
                        BasicComponent(summary = stringResource(R.string.diagnostics_intro))
                    }
                    item(key = "contention") {
                        SwitchPreference(
                            checked = contention,
                            onCheckedChange = { contention = it },
                            title = stringResource(R.string.diagnostics_contention),
                            summary = stringResource(R.string.diagnostics_contention_sum),
                            enabled = !capturing,
                        )
                    }
                    item(key = "trace") {
                        SwitchPreference(
                            checked = trace,
                            onCheckedChange = { trace = it },
                            title = stringResource(R.string.diagnostics_trace),
                            enabled = !capturing,
                        )
                    }
                    item(key = "logs") {
                        SwitchPreference(
                            checked = includeLogs,
                            onCheckedChange = { includeLogs = it },
                            title = stringResource(R.string.diagnostics_include_logs),
                            summary = stringResource(R.string.diagnostics_include_logs_sum),
                            enabled = !capturing,
                        )
                    }
                    item(key = "start") {
                        BasicComponent(
                            title = stringResource(R.string.diagnostics_start),
                            summary = stringResource(R.string.settings_diagnostics_sum),
                            enabled = !capturing,
                            onClick = {
                                DiagnosticsCapture.start(
                                    DiagnosticsCapture.Options(contention, trace, includeLogs)
                                )
                            },
                        )
                    }
                }
            }
        }
        // The running capture: the official progress row with the countdown, and Stop beside it.
        // Reading the revision in the list scope (not composable) re-runs the items on every tick.
        revision
        if (capturing) {
            val elapsed = DiagnosticsCapture.elapsedMs
            val stopping = DiagnosticsCapture.stopping
            val total = DiagnosticsCapture.CAPTURE_MS.toLong()
            val finishing = elapsed >= total || stopping
            item(key = "running") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    // BasicComponent already applies the 16dp preference-row inset; only the progress
                    // bar needs its own horizontal padding (no extra Column padding around the row).
                    Column(Modifier.fillMaxWidth()) {
                        BasicComponent(
                            title = if (finishing) {
                                stringResource(R.string.diagnostics_finishing)
                            } else {
                                stringResource(R.string.diagnostics_recording, clockText(total - elapsed))
                            },
                            summary = stringResource(R.string.coui_diagnostics_stop),
                            enabled = !stopping,
                            onClick = { DiagnosticsCapture.stop() },
                        )
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            progress = if (finishing) null else (elapsed.toFloat() / total).coerceIn(0f, 1f),
                        )
                    }
                }
            }
        }
        val error = DiagnosticsCapture.lastError
        val last = lastInfo
        if (!capturing && (error != null || last != null)) {
            item(key = "result") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "status") {
                            BasicComponent(
                                title = if (error != null) {
                                    stringResource(R.string.diagnostics_profile)
                                } else {
                                    stringResource(
                                        R.string.diagnostics_saved, last!!.first.name,
                                        Formatter.formatFileSize(context, last.second),
                                    )
                                },
                                summary = error,
                                summaryColor = if (error != null) {
                                    BasicComponentDefaults.summaryColor(
                                        color = COUITheme.colorScheme.error,
                                    )
                                } else {
                                    BasicComponentDefaults.summaryColor(
                                        color = COUITheme.colorScheme.labelSecondary,
                                    )
                                },
                            )
                        }
                        if (error == null && last != null) {
                            item(key = "share") {
                                BasicComponent(
                                    title = stringResource(R.string.coui_diagnostics_share),
                                    summary = last.first.name,
                                    onClick = {
                                        if (!share(context, last.first)) {
                                            scope.launch {
                                                snackbar.showSnackbar(context.getString(R.string.share_target_missing))
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun share(context: Context, file: File): Boolean {
    val uri = FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".cache", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(DiagnosticsCapture.MIME)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(file.name, uri)
    return try {
        context.startActivity(Intent.createChooser(send, context.getString(R.string.abc_shareactionprovider_share_with)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

private fun clockText(ms: Long): String {
    val secs = (ms.coerceAtLeast(0) + 999) / 1000
    return "%d:%02d".format(secs / 60, secs % 60)
}
