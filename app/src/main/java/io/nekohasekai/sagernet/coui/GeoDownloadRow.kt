package io.nekohasekai.sagernet.coui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.suqi8.coui.kmp.basic.InstallLoadState
import io.github.suqi8.coui.kmp.preference.LoadInstallProgressPreference
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.XrayGeoAssets
import io.nekohasekai.sagernet.ktx.readableMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The geo-assets "download now" row as the official progress row: the capsule shows the live percent
 * while the files download one after the other, Retry after a failure, and the row summary reports
 * the last result. The View screen's progress dialog becomes this in-row state.
 */
@Composable
internal fun GeoDownloadRow(row: SettingRow, enabled: Boolean) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var state by remember { mutableStateOf(InstallLoadState.Idle) }
    var progress by remember { mutableStateOf(0f) }
    var result by remember { mutableStateOf<String?>(null) }
    // The capsule is 52dp (zh) / 82dp (en): a short label, the row title carries the full wording.
    val idleLabel = stringResource(R.string.coui_update_now)
    val retry = stringResource(R.string.coui_update_retry)
    val progressText = when (state) {
        InstallLoadState.Loading -> if (progress > 0f) "${(progress * 100).toInt()}%" else idleLabel
        InstallLoadState.Failed -> retry
        else -> idleLabel
    }
    LoadInstallProgressPreference(
        title = row.title,
        summary = result ?: row.summary,
        progressText = progressText,
        state = state,
        progress = progress,
        enabled = enabled && state != InstallLoadState.Loading,
        onProgressClick = {
            if (job?.isActive == true) return@LoadInstallProgressPreference
            state = InstallLoadState.Loading
            progress = 0f
            result = null
            job = scope.launch {
                val errors = ArrayList<String>()
                try {
                    for (file in XrayGeoAssets.FILES) {
                        try {
                            XrayGeoAssets.download(file, force = true) { p ->
                                if (p.total > 0) progress = p.bytes.toFloat() / p.total
                            }
                        } catch (e: XrayGeoAssets.DownloadException) {
                            errors.add(e.readableMessage)
                        }
                    }
                } finally {
                    state = if (errors.isEmpty()) InstallLoadState.Idle else InstallLoadState.Failed
                    result = if (errors.isEmpty()) null else errors.joinToString("\n")
                }
            }
        },
    )
}
