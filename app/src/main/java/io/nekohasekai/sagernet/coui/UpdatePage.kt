package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.update.UpdateManager
import io.nekohasekai.sagernet.coui.kit.BasicComponent
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory

/**
 * Check for updates against the fork's releases (the COUI build line). Drives UpdateManager and shows its state.
 */
@Composable
fun UpdatePage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by UpdateManager.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        UpdateManager.uiVisible = true
        if (state is UpdateManager.State.Idle) UpdateManager.check()
    }

    CouiPage(
        title = stringResource(R.string.update_check),
        modifier = modifier,
        onBack = {
            UpdateManager.uiVisible = false
            onBack()
        },
        wide = isWideWindow(),
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.update_check)) }
        item(key = "state") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "current") {
                        BasicComponent(
                            title = stringResource(R.string.update_current_version, BuildConfig.VERSION_NAME),
                        )
                    }
                    item(key = "status") {
                        val text = when (val s = state) {
                            is UpdateManager.State.Checking -> stringResource(R.string.update_checking)
                            is UpdateManager.State.UpToDate -> stringResource(R.string.update_up_to_date)
                            is UpdateManager.State.Available -> stringResource(R.string.update_new_version, s.offer.versionName)
                            is UpdateManager.State.Downloading -> stringResource(R.string.update_downloading)
                            is UpdateManager.State.Verifying -> stringResource(R.string.update_verifying)
                            is UpdateManager.State.Installing -> stringResource(R.string.update_installing)
                            is UpdateManager.State.Failed -> s.message
                            else -> ""
                        }
                        BasicComponent(title = text)
                    }
                    if (state is UpdateManager.State.Available) {
                        item(key = "update") {
                            BasicComponent(
                                title = stringResource(R.string.update_action_update),
                                onClick = { UpdateManager.download((state as UpdateManager.State.Available).offer) },
                            )
                        }
                    }
                    if (state is UpdateManager.State.Failed) {
                        item(key = "retry") {
                            BasicComponent(title = stringResource(R.string.update_action_retry), onClick = { UpdateManager.check() })
                        }
                    }
                }
            }
        }
    }
}
