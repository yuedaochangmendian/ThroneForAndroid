package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.ArrowPreference
import io.nekohasekai.sagernet.coui.kit.BasicComponent
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.KitFab
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.SwipeActionItem
import io.nekohasekai.sagernet.coui.kit.rememberSwipeActionItemState
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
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
    val colors = CouiPageDefaults.themeColors()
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
            KitFab(onClick = { onEditGroup(0L) }) {
                Icon(
                    modifier = Modifier.size(24.dp),
                    imageVector = KitIcons.Add,
                    contentDescription = stringResource(R.string.grp_new_group),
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
                                    current = group.id == currentId,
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

        item(key = "tail") { Spacer(Modifier.height(96.dp)) }
    }
}
