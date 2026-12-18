package io.nekohasekai.sagernet.coui.page

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.ktx.launchCustomTab
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.update.UpdateChecker
import io.nekohasekai.sagernet.update.UpdateManager

/**
 * Check for updates against the fork's releases (the COUI build line). Drives UpdateManager and shows its state.
 * The page owns UpdateManager.uiVisible for its whole composition lifetime (including system back / activity
 * destruction), so a failure that arrives after leaving the page still raises the notification.
 */
@Composable
fun UpdatePage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by UpdateManager.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> UpdateManager.uiVisible = true
                Lifecycle.Event.ON_STOP -> UpdateManager.uiVisible = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        UpdateManager.uiVisible = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            UpdateManager.uiVisible = false
        }
    }
    LaunchedEffect(Unit) {
        if (UpdateManager.state.value is UpdateManager.State.Idle) UpdateManager.check()
    }

    fun openReleasePage(offer: UpdateChecker.Offer?) {
        val url = offer?.release?.htmlUrl ?: UpdateChecker.RELEASES_PAGE
        try {
            context.launchCustomTab(url)
        } catch (_: Exception) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        }
    }

    val availableOffer = (state as? UpdateManager.State.Available)?.offer
    val browserOnlyReason = availableOffer?.takeIf { !it.installable }?.let {
        it.browserReason ?: stringResource(R.string.update_reason_no_manifest)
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
                        val s = state
                        val text = when (s) {
                            is UpdateManager.State.Checking -> stringResource(R.string.update_checking)
                            is UpdateManager.State.UpToDate -> stringResource(R.string.update_up_to_date)
                            is UpdateManager.State.Available -> stringResource(R.string.update_new_version, s.offer.versionName)
                            is UpdateManager.State.Downloading -> stringResource(R.string.update_downloading)
                            is UpdateManager.State.Verifying -> stringResource(R.string.update_verifying)
                            is UpdateManager.State.Installing -> stringResource(R.string.update_installing)
                            is UpdateManager.State.Failed -> s.message
                            else -> ""
                        }
                        val colors = COUITheme.colorScheme
                        val failed = s is UpdateManager.State.Failed
                        val busy = s is UpdateManager.State.Checking ||
                            s is UpdateManager.State.Downloading ||
                            s is UpdateManager.State.Verifying ||
                            s is UpdateManager.State.Installing
                        val progress = (s as? UpdateManager.State.Downloading)?.let { downloading ->
                            if (downloading.total > 0L) {
                                (downloading.done.toFloat() / downloading.total).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                        }
                        Column(Modifier.fillMaxWidth()) {
                            BasicComponent(
                                title = text,
                                titleColor = BasicComponentDefaults.titleColor(
                                    color = if (failed) colors.error else colors.labelPrimary,
                                ),
                            )
                            if (busy) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                    progress = progress,
                                )
                            }
                        }
                    }
                    val offer = availableOffer
                    if (offer != null) {
                        if (offer.installable) {
                            item(key = "update") {
                                BasicComponent(
                                    title = stringResource(R.string.update_action_update),
                                    onClick = { UpdateManager.download(offer) },
                                )
                            }
                        } else {
                            val reason = browserOnlyReason ?: ""
                            item(key = "browser-reason") {
                                BasicComponent(
                                    title = stringResource(R.string.update_browser_only, reason),
                                    onClick = { openReleasePage(offer) },
                                )
                            }
                        }
                        item(key = "available-browser") {
                            BasicComponent(
                                title = stringResource(R.string.update_action_browser),
                                onClick = { openReleasePage(offer) },
                            )
                        }
                    }
                    if (state is UpdateManager.State.Failed) {
                        val failed = state as UpdateManager.State.Failed
                        item(key = "retry") {
                            BasicComponent(
                                title = stringResource(R.string.update_action_retry),
                                onClick = { UpdateManager.check() },
                            )
                        }
                        item(key = "failed-browser") {
                            BasicComponent(
                                title = stringResource(R.string.update_action_browser),
                                onClick = { openReleasePage(failed.offer) },
                            )
                        }
                    }
                }
            }
        }
    }
}
