package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.basic.rememberSwipeActionItemState
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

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
    onBackdrop: ((LayerBackdrop?) -> Unit)? = null,
) {
    val dataVersion = rememberDataVersion()
    val groups = remember(dataVersion) { GroupRepo.all() }
    val currentId = remember(dataVersion) { GroupRepo.currentId() }
    val queue = rememberSubscriptionQueue()

    val subscriptions = groups.filter { it.url.isNotEmpty() }
    val plainGroups = groups.filter { it.url.isEmpty() }
    var addMenu by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ProxyGroup?>(null) }
    // The pull gesture's own spinner: the queue is fire-and-forget, so hold it until every gid left the queue.
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing, queue.states) {
        if (refreshing && queue.states.isEmpty()) {
            delay(400)
            refreshing = false
        }
    }

    CouiPage(
        title = stringResource(R.string.subscriptions),
        modifier = modifier,
        wide = isWideWindow(),
        onBackdrop = onBackdrop,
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
                        runOnDefaultDispatcher { GroupRepo.delete(target.id) }
                    },
                    onDismiss = { deleteTarget = null },
                )
            }
        },
    ) {
        item(key = "cat-sub") { PreferenceCategory(title = stringResource(R.string.subscriptions)) }
        item(key = "subs") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    subscriptions.forEach { group ->
                        item(key = "sub-${group.id}") {
                            val count = remember(dataVersion, group.id) {
                                SagerDatabase.proxyDao.countByGroup(group.id).toInt()
                            }
                            val lastUpdate = if (group.subLastUpdate > 0) {
                                stringResource(
                                    R.string.grp_last_update,
                                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                        .format(Date(group.subLastUpdate * 1000)),
                                )
                            } else {
                                ""
                            }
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
        }

        item(key = "cat-groups") { PreferenceCategory(title = stringResource(R.string.menu_group)) }
        item(key = "groups") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    plainGroups.forEach { group ->
                        item(key = "g-${group.id}") {
                            val count = remember(dataVersion, group.id) {
                                SagerDatabase.proxyDao.countByGroup(group.id).toInt()
                            }
                            val rowColor = COUITheme.colorScheme.cardBackground
                            val swipeState = rememberSwipeActionItemState()
                            SwipeActionItem(
                                actions = emptyList(),
                                onActionClick = {},
                                state = swipeState,
                                onDelete = { deleteTarget = group },
                                deleteContentDescription = stringResource(R.string.delete),
                            ) {
                                ArrowPreference(
                                    modifier = Modifier.background(rowColor),
                                    title = group.displayName() + if (group.id == currentId) " ✓" else "",
                                    summary = pluralStringResource(R.plurals.grp_profile_count, count, count),
                                    onClick = { onEditGroup(group.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "shell_tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
    }
}
