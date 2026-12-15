package io.nekohasekai.sagernet.coui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import io.nekohasekai.sagernet.coui.kit.InstallLoadState
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.LoadInstallProgressPreference
import io.nekohasekai.sagernet.coui.kit.SwipeActionItem
import io.nekohasekai.sagernet.coui.kit.rememberSwipeActionItemState
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.group.SubscriptionQueue

/**
 * The subscription queue as the list pages show it: the :bg queue's queued/running states plus the
 * gids whose last refresh reported an error. A success report clears the failure again, so a row
 * never stays stuck on Retry after a later update worked.
 */
class SubscriptionQueueUi {
    var states by mutableStateOf<Map<Long, Int>>(emptyMap())
        internal set
    var failed by mutableStateOf<Set<Long>>(emptySet())
        internal set

    /** The install-load state of one group's refresh. */
    fun stateOf(gid: Long): InstallLoadState = when {
        gid in failed -> InstallLoadState.Failed
        states[gid] == SubscriptionQueue.STATE_RUNNING -> InstallLoadState.Loading
        states[gid] == SubscriptionQueue.STATE_QUEUED -> InstallLoadState.Paused
        else -> InstallLoadState.Idle
    }

    fun retry(gid: Long) {
        failed = failed - gid
        SubscriptionClient.refreshGroup(gid, true)
    }

    fun refreshAll() {
        failed = emptySet()
        SubscriptionClient.refreshAll(false)
    }
}

/** Collects the queue states and error reports for as long as the page is composed. */
@Composable
fun rememberSubscriptionQueue(): SubscriptionQueueUi {
    val ui = remember { SubscriptionQueueUi() }
    val states by SubscriptionClient.states.collectAsStateWithLifecycle()
    LaunchedEffect(states) { ui.states = states }
    LaunchedEffect(Unit) {
        SubscriptionClient.reports.collect { report ->
            if (report.gid > 0) {
                ui.failed = if (report.error) ui.failed + report.gid else ui.failed - report.gid
            }
        }
    }
    return ui
}

/**
 * One subscription group as the official download-progress row inside a swipe-to-remove wrapper:
 * the queue capsule (Update / Queued / Updating / Retry) on the end, the row body opens the editor.
 */
@Composable
fun SubscriptionQueueRow(
    group: ProxyGroup,
    queue: SubscriptionQueueUi,
    current: Boolean,
    summary: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val state = queue.stateOf(group.id)
    val progressText = stringResource(
        when (state) {
            InstallLoadState.Failed -> R.string.coui_update_retry
            InstallLoadState.Loading -> R.string.coui_update_running
            InstallLoadState.Paused -> R.string.coui_update_queued
            InstallLoadState.Idle -> R.string.coui_update_now
        },
    )
    val swipeState = rememberSwipeActionItemState()
    SwipeActionItem(
        actions = emptyList(),
        onActionClick = {},
        state = swipeState,
        onDelete = onDelete,
        deleteContentDescription = stringResource(R.string.delete),
    ) {
        LoadInstallProgressPreference(
            title = group.displayName(),
            summary = summary,
            progressText = progressText,
            state = state,
            onProgressClick = { queue.retry(group.id) },
            onClick = onEdit,
            titleSuffix = if (current) {
                {
                    Icon(
                        modifier = Modifier.size(18.dp),
                        imageVector = KitIcons.Ok,
                        contentDescription = stringResource(R.string.coui_current_group),
                        tint = CouiPageDefaults.themeColors().accent,
                    )
                }
            } else {
                null
            },
        )
    }
}
