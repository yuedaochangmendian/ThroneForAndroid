package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.InstallLoadState
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.basic.rememberSwipeActionItemState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.LoadInstallProgressPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.group.SubscriptionQueue
import io.nekohasekai.sagernet.outbound.`import`.ReportAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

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

/** Process-wide owner of the queue state and failed-gid set, so leaving the subscription page loses nothing. */
internal object SubscriptionQueueStore {
    val ui = SubscriptionQueueUi()
    private val reportLock = Any()
    private val pendingReports = ArrayDeque<SubscriptionClient.Report>()
    private val _uiReports = MutableStateFlow<List<SubscriptionClient.Report>>(emptyList())
    val uiReports: StateFlow<List<SubscriptionClient.Report>> = _uiReports
    @Volatile
    private var installed = false

    private fun enqueueReport(report: SubscriptionClient.Report) {
        synchronized(reportLock) {
            if (pendingReports.size >= MAX_PENDING_REPORTS) pendingReports.removeFirst()
            pendingReports.addLast(report)
            _uiReports.value = pendingReports.toList()
        }
    }

    /** Called by the UI after it handled the first queued report; reports arriving while stopped stay queued. */
    fun consumeReport(report: SubscriptionClient.Report) {
        synchronized(reportLock) {
            if (pendingReports.firstOrNull() == report) pendingReports.removeFirst() else pendingReports.remove(report)
            _uiReports.value = pendingReports.toList()
        }
    }

    fun install() {
        if (installed) return
        installed = true
        ui.states = SubscriptionClient.states.value
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            launch {
                SubscriptionClient.states.collect { ui.states = it }
            }
            launch {
                SubscriptionClient.reports.collect { report ->
                    if (report.gid > 0) {
                        val current = ui.failed
                        ui.failed = if (report.error) current + report.gid else current - report.gid
                    }
                    enqueueReport(report)
                }
            }
        }
    }

    private const val MAX_PENDING_REPORTS = 32
}

/** Returns the shared queue state; the collector lives for the app process rather than the composed page. */
@Composable
fun rememberSubscriptionQueue(): SubscriptionQueueUi {
    SubscriptionQueueStore.install()
    return SubscriptionQueueStore.ui
}

/** One popup report (a change summary / import actions) rendered with the COUI dialog frame. */
@Composable
fun SubscriptionReportOverlay(
    title: String,
    text: String,
    actions: List<ReportAction>,
    onAction: (ReportAction) -> Unit,
    onDismiss: () -> Unit,
) {
    CouiOverlayDialog(
        title = title,
        summary = text.ifBlank { null },
        onDismissRequest = onDismiss,
    ) {
        if (actions.isEmpty()) {
            DialogButtonBar(
                negative = null,
                positive = DialogButtonBarAction(
                    text = stringResource(android.R.string.ok),
                    recommended = true,
                    onClick = onDismiss,
                ),
            )
        } else {
            Column {
                actions.forEach { action ->
                    BasicComponent(title = action.label, onClick = { onAction(action) })
                }
                DialogButtonBar(
                    negative = DialogButtonBarAction(
                        text = stringResource(android.R.string.cancel),
                        onClick = onDismiss,
                    ),
                    positive = null,
                )
            }
        }
    }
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
            startAction = if (current) {
                {
                    Icon(
                        imageVector = COUIIcons.Ok,
                        contentDescription = stringResource(R.string.zz_ui_current_group),
                        tint = COUITheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                null
            },
            onProgressClick = { queue.retry(group.id) },
            onClick = onEdit,
        )
    }
}
