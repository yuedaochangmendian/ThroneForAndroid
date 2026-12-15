package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import io.nekohasekai.sagernet.coui.kit.ArrowPreference
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.IconButton
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.SwipeActionItem
import io.nekohasekai.sagernet.coui.kit.rememberSwipeActionItemState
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
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val dataVersion = rememberDataVersion()
    val colors = CouiPageDefaults.themeColors()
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

    val addMenuItems: List<CouiMenuItem<() -> Unit>> = listOf(
        CouiMenuItem(value = onAddSubscription, text = stringResource(R.string.grp_add_subscription), icon = KitIcons.Rss),
        CouiMenuItem(value = { onEditGroup(0L) }, text = stringResource(R.string.grp_new_group), icon = KitIcons.FilePlus),
        CouiMenuItem(value = { queue.refreshAll() }, text = stringResource(R.string.update_all_subscription), icon = KitIcons.Refresh),
    )

    CouiPage(
        title = stringResource(R.string.subscriptions),
        modifier = modifier,
        wide = isWideWindow(),
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            queue.refreshAll()
        },
        actions = {
            Box {
                IconButton(onClick = { addMenu = true }) {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = KitIcons.Add,
                        contentDescription = stringResource(R.string.grp_add_subscription),
                    )
                }
                Menu(
                    expanded = addMenu,
                    onDismissRequest = { addMenu = false },
                    items = addMenuItems,
                    onItemClick = { item ->
                        addMenu = false
                        item.value()
                    },
                    headerText = stringResource(R.string.subscriptions),
                    offset = DpOffset(0.dp, 4.dp),
                )
            }
        },
        overlays = {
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
        if (subscriptions.isEmpty() && plainGroups.isEmpty()) {
            item(key = "empty") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    EmptyState(
                        icon = KitIcons.Inbox,
                        title = stringResource(R.string.coui_empty_groups),
                        actionText = stringResource(R.string.grp_add_subscription),
                        onActionClick = onAddSubscription,
                    )
                }
            }
        }

        if (subscriptions.isNotEmpty()) {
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
        }

        if (plainGroups.isNotEmpty()) {
            item(key = "cat-groups") { PreferenceCategory(title = stringResource(R.string.menu_group)) }
            item(key = "groups") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        plainGroups.forEach { group ->
                            item(key = "g-${group.id}") {
                                val count = remember(dataVersion, group.id) {
                                    SagerDatabase.proxyDao.countByGroup(group.id).toInt()
                                }
                                val swipeState = rememberSwipeActionItemState()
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
                                        onClick = { onEditGroup(group.id) },
                                        titleSuffix = if (group.id == currentId) {
                                            {
                                                Icon(
                                                    modifier = Modifier.size(18.dp),
                                                    imageVector = KitIcons.Ok,
                                                    contentDescription = stringResource(R.string.coui_current_group),
                                                    tint = colors.accent,
                                                )
                                            }
                                        } else {
                                            null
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
}
