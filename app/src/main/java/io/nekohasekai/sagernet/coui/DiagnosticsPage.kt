package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.settings.DiagnosticsCapture
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference

/**
 * Diagnostics: capture a performance profile of the core process (contention / trace / logs) and share the zip.
 * Reuses DiagnosticsCapture from the View version.
 */
@Composable
fun DiagnosticsPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var contention by remember { mutableStateOf(false) }
    var trace by remember { mutableStateOf(false) }
    var includeLogs by remember { mutableStateOf(true) }
    var running by remember { mutableStateOf(false) }

    CouiPage(
        title = stringResource(R.string.settings_diagnostics),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.settings_diagnostics)) }
        item(key = "opts") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "contention") {
                        SwitchPreference(checked = contention, onCheckedChange = { contention = it }, title = "Contention")
                    }
                    item(key = "trace") {
                        SwitchPreference(checked = trace, onCheckedChange = { trace = it }, title = "Trace")
                    }
                    item(key = "logs") {
                        SwitchPreference(checked = includeLogs, onCheckedChange = { includeLogs = it }, title = stringResource(R.string.menu_log))
                    }
                    item(key = "start") {
                        BasicComponent(
                            title = if (running) "…" else stringResource(R.string.settings_diagnostics),
                            onClick = {
                                if (!running) {
                                    running = true
                                    DiagnosticsCapture.start(
                                        DiagnosticsCapture.Options(contention, trace, includeLogs)
                                    )
                                } else {
                                    DiagnosticsCapture.stop()
                                    running = false
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
