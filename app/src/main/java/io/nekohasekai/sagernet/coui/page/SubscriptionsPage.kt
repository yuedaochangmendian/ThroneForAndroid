package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.rememberSwipeActionItemState
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.rememberSelectionVersion
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.rememberSubscriptionQueue
import io.nekohasekai.sagernet.coui.ui.SubscriptionQueueRow
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.R
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The 订阅 tab: every group in two sections — subscription groups (URL, last update, profile count,
 * the official download-progress row fed by the :bg queue state) and normal groups. Tapping a group
 * opens its editor; swiping a row left removes it (with confirmation); pulling down updates every
 * subscription. The add actions create a subscription / group.
 */
@Composable
fun SubscriptionsPage(
    onEditGroup: (Long) -> Unit,
    onAddSubscription: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    snackbarHostState: SnackbarHostState? = null,
) {
    val dataVersion = rememberDataVersion()
    val selectionVersion = rememberSelectionVersion()
    val scope = rememberCoroutineScope()
    val localSnackbar = remember { SnackbarHostState() }
    val snackbar = snackbarHostState ?: localSnackbar
    var groups by remember { mutableStateOf<List<ProxyGroup>>(emptyList()) }
    var currentId by remember { mutableLongStateOf(-1L) }
    var counts by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    var loaded by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }
    val queue = rememberSubscriptionQueue()

    // Groups/current selection and per-group profile counts are read off the main thread. The current group can
    // change outside the database listeners (GroupRepo.setCurrent), so selectionVersion also triggers a reload.
    LaunchedEffect(dataVersion, selectionVersion, retryKey) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val all = GroupRepo.all()
                val current = GroupRepo.currentId()
                val countMap = all.associate { group ->
                    group.id to runCatching { SagerDatabase.proxyDao.countByGroup(group.id).toInt() }.getOrDefault(0)
                }
                Triple(all, current, countMap)
            }
        }
        result.onSuccess { value ->
            loadError = null
            groups = value.first
            currentId = value.second
            counts = value.third
            loaded = true
        }.onFailure { e ->
            loadError = e.readableMessage
        }
    }

    val subscriptions = groups.filter { it.url.isNotEmpty() }
    val plainGroups = groups.filter { it.url.isEmpty() }
    var addMenu by rememberSaveable { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ProxyGroup?>(null) }
    // The pull gesture's own spinner: follow the actual queue states. Give the binder call a short grace to
    // register its queued/running states, then wait until they actually drain (with a tiny idle debounce).
    var refreshing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (!refreshing) return@LaunchedEffect
        var sawActive = false
        withTimeoutOrNull(1200L) {
            snapshotFlow { queue.states.isNotEmpty() }.first { it }
            sawActive = true
        }
        if (!sawActive && queue.states.isNotEmpty()) sawActive = true
        if (sawActive) {
            snapshotFlow { queue.states.isEmpty() }.first { it }
            delay(250L)
            if (queue.states.isNotEmpty()) snapshotFlow { queue.states.isEmpty() }.first { it }
        }
        refreshing = false
    }

    CouiPage(
        title = stringResource(R.string.subscriptions),
        modifier = modifier,
        wide = isWideWindow(),
        snackbarHostState = if (snackbarHostState == null) snackbar else null,
        bottomInset = bottomInset,
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            queue.refreshAll()
        },
        actions = {
            IconButton(onClick = { addMenu = true }) {
                Icon(imageVector = COUIIcons.Add, contentDescription = stringResource(R.string.grp_add_subscription))
            }
        },
        overlays = {
            if (addMenu) {
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.subscriptions),
                    items = listOf(
                        stringResource(R.string.grp_add_subscription),
                        stringResource(R.string.grp_new_group),
                        stringResource(R.string.update_all_subscription),
                    ),
                    onPick = { i ->
                        addMenu = false
                        when (i) {
                            0 -> onAddSubscription()
                            1 -> onEditGroup(0L)
                            2 -> queue.refreshAll()
                        }
                    },
                    onDismiss = { addMenu = false },
                )
            }
            val target = deleteTarget
            if (target != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.delete),
                    summary = target.displayName(),
                    confirmText = stringResource(R.string.delete),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        deleteTarget = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { GroupRepo.delete(target.id) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Logs.w(e)
                                snackbar.showSnackbar(e.readableMessage)
                            }
                        }
                    },
                    onDismiss = { deleteTarget = null },
                )
            }
        },
    ) {
        val error = loadError
        if (error != null) {
            item(key = "load-error") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "load-error-row") {
                            BasicComponent(
                                title = stringResource(R.string.coui_update_retry),
                                summary = error,
                                summaryColor = BasicComponentDefaults.summaryColor(
                                    color = COUITheme.colorScheme.error,
                                ),
                                onClick = {
                                    loadError = null
                                    retryKey++
                                },
                            )
                        }
                    }
                }
            }
        }
        if (!loaded) {
            if (error == null) {
                item(key = "loading") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            item(key = "loading-row") {
                                BasicComponent(title = stringResource(R.string.coui_loading))
                            }
                        }
                    }
                }
            }
            return@CouiPage
        }
        if (groups.isEmpty()) {
            if (error == null) {
                item(key = "empty") {
                    EmptyState(
                        title = stringResource(R.string.zz_ui_no_subscriptions),
                        actionText = stringResource(R.string.grp_add_subscription),
                        onActionClick = onAddSubscription,
                    )
                }
            }
            return@CouiPage
        }
        item(key = "cat-sub") { PreferenceCategory(title = stringResource(R.string.subscriptions)) }
        items(subscriptions, key = { group -> "sub-${group.id}" }) { group ->
            val count = counts[group.id] ?: 0
            val lastUpdate = if (group.subLastUpdate > 0) {
                stringResource(
                    R.string.grp_last_update,
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        .format(Date(group.subLastUpdate * 1000)),
                )
            } else {
                ""
            }
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "sub-${group.id}") {
                        SubscriptionQueueRow(
                            group = group,
                            queue = queue,
                            current = group.id == currentId,
                            summary = listOfNotNull(
                                group.url.takeIf { it.isNotEmpty() },
                                pluralStringResource(R.plurals.grp_profile_count, count, count),
                                lastUpdate.takeIf { it.isNotEmpty() },
                            ).joinToString(" · "),
                            onEdit = { onEditGroup(group.id) },
                            onDelete = { deleteTarget = group },
                        )
                    }
                }
            }
        }

        item(key = "cat-groups") { PreferenceCategory(title = stringResource(R.string.menu_group)) }
        items(plainGroups, key = { group -> "g-${group.id}" }) { group ->
            val count = counts[group.id] ?: 0
            val swipeState = rememberSwipeActionItemState()
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "g-${group.id}") {
                        SwipeActionItem(
                            actions = emptyList(),
                            onActionClick = {},
                            state = swipeState,
                            onDelete = { deleteTarget = group },
                            deleteContentDescription = stringResource(R.string.delete),
                        ) {
                            ArrowPreference(
                                title = group.displayName(),
                                summary = pluralStringResource(R.plurals.grp_profile_count, count, count),
                                selected = group.id == currentId,
                                onClick = { onEditGroup(group.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}
