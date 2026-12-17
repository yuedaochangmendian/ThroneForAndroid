package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.FloatingActionButton
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.rememberSwipeActionItemState
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.rememberSubscriptionQueue
import io.nekohasekai.sagernet.coui.ui.SubscriptionQueueRow
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.profiles.SubscriptionInfoCard
import java.text.DateFormat
import java.util.Date

/**
 * The groups & subscriptions page: every group with its member count, subscriptions with their quota /
 * expiry and the official download-progress row, "update all", and the add-subscription / new-group
 * entries. Swiping a group row left removes it (with confirmation).
 */
@Composable
fun GroupsPage(
    onBack: () -> Unit,
    onEditGroup: (Long) -> Unit,
    onAddSubscription: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dataVersion = rememberDataVersion()
    val groups = remember(dataVersion) { GroupRepo.all() }
    val currentId = remember(dataVersion) { GroupRepo.currentId() }
    val queue = rememberSubscriptionQueue()
    var deleteTarget by remember { mutableStateOf<ProxyGroup?>(null) }

    val subscriptions = groups.filter { it.url.isNotEmpty() }
    val plainGroups = groups.filter { it.url.isEmpty() }

    CouiPage(
        title = stringResource(R.string.menu_group),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        floatingActionButton = {
            FloatingActionButton(onClick = { onEditGroup(0L) }) {
                Icon(imageVector = COUIIcons.Add, contentDescription = stringResource(R.string.grp_new_group))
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
        if (subscriptions.isNotEmpty()) {
            item(key = "cat-sub") { PreferenceCategory(title = stringResource(R.string.subscriptions)) }
            item(key = "subs") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        subscriptions.forEach { group ->
                            item(key = "sub-${group.id}") {
                                val count = remember(dataVersion, group.id) {
                                    SagerDatabase.proxyDao.countByGroup(group.id).toInt()
                                }
                                val info = group.subMetadata
                                val quota = SubscriptionInfoCard.summary(context, info)
                                val lastUpdate = if (group.subLastUpdate > 0) {
                                    stringResource(
                                        R.string.grp_last_update,
                                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                            .format(Date(group.subLastUpdate * 1000)),
                                    )
                                } else ""
                                SubscriptionQueueRow(
                                    group = group,
                                    queue = queue,
                                    current = false,
                                    summary = listOfNotNull(
                                        pluralStringResource(R.plurals.grp_profile_count, count, count),
                                        quota.takeIf { it.isNotEmpty() },
                                        lastUpdate.takeIf { it.isNotEmpty() },
                                    ).joinToString(" · "),
                                    onEdit = { onEditGroup(group.id) },
                                    onDelete = { deleteTarget = group },
                                )
                            }
                        }
                        item(key = "sub-update-all") {
                            BasicComponent(
                                title = stringResource(R.string.update_all_subscription),
                                onClick = { queue.refreshAll() },
                            )
                        }
                        item(key = "sub-add") {
                            ArrowPreference(
                                title = stringResource(R.string.grp_add_subscription),
                                onClick = onAddSubscription,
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
                    item(key = "g-new") {
                        ArrowPreference(
                            title = stringResource(R.string.grp_new_group),
                            onClick = { onEditGroup(0L) },
                        )
                    }
                }
            }
        }

        if (subscriptions.isEmpty()) {
            item(key = "sub-add-empty") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "sub-add-row") {
                            ArrowPreference(
                                title = stringResource(R.string.grp_add_subscription),
                                onClick = onAddSubscription,
                            )
                        }
                    }
                }
            }
        }
    }
}
