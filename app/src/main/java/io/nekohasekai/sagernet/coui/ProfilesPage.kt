package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.icon.Icon
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.ChipTabRow
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.IconButton
import io.nekohasekai.sagernet.coui.kit.KitColors
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.RadioButtonPreference
import io.nekohasekai.sagernet.coui.kit.SwipeAction
import io.nekohasekai.sagernet.coui.kit.SwipeActionItem
import io.nekohasekai.sagernet.coui.kit.TagView
import io.nekohasekai.sagernet.coui.kit.rememberSwipeActionItemState
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.ui.test.TestSessionClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The profiles page: group chip tabs over the member list, the running profile marked, tap to switch,
 * swipe left to edit / remove, pull down to URL-test the group. Selection writes through the same
 * [ServiceBridge.switchProfile] the notification's switch action uses. Used as the 配置 tab
 * (`onBack == null`) and as a pushed page.
 */
@Composable
fun ProfilesPage(
    onBack: (() -> Unit)? = null,
    onEdit: (ProxyEntity) -> Unit,
    onAdd: () -> Unit,
    onImportClipboard: () -> Unit,
    onImportUrl: () -> Unit,
    onImportFile: () -> Unit,
    onScan: () -> Unit,
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dataVersion = rememberDataVersion()
    val scope = rememberCoroutineScope()
    // :bg writes latency straight to the DAO without bumping the data version, so a finished test would leave the
    // rows stale. Re-read whenever the test session's state changes.
    val testState by io.nekohasekai.sagernet.ui.test.TestSessionClient.state.collectAsStateWithLifecycle()
    val revision = dataVersion + testState.hashCode()

    val groups = remember(dataVersion) { GroupRepo.all() }
    var groupIndex by remember {
        mutableIntStateOf(groups.indexOfFirst { it.id == GroupRepo.currentId() }.coerceAtLeast(0))
    }
    val group = groups.getOrNull(groupIndex)
    val profiles = remember(revision, group?.id) {
        group?.let { SagerDatabase.proxyDao.getByGroup(it.id) } ?: emptyList()
    }
    val selectedId = remember(revision) { DataStore.selectedProxy }
    val runningId = remember(revision) { ProfileManager.runningProfileId() }
    var deleteTarget by remember { mutableStateOf<ProxyEntity?>(null) }
    var addMenu by remember { mutableStateOf(false) }
    // The pull gesture tests the group; the spinner follows the session, not the fire-and-forget call.
    val testing = testState.running
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing, testing) {
        if (refreshing && !testing) {
            // The session publishes its running state synchronously on start; a beat later it is
            // still false only when the test already finished (or never started).
            delay(400)
            refreshing = false
        }
    }

    val addMenuItems: List<CouiMenuItem<() -> Unit>> = buildList {
        // The button used to be the protocol picker; keep that reachable now that it is a menu.
        add(CouiMenuItem(value = onAdd, text = stringResource(R.string.add_profile)))
        add(CouiMenuItem(value = onImportClipboard, text = stringResource(R.string.import_clipboard)))
        add(CouiMenuItem(value = onImportUrl, text = stringResource(R.string.import_url)))
        add(CouiMenuItem(value = onImportFile, text = stringResource(R.string.import_file)))
        add(CouiMenuItem(value = onScan, text = stringResource(R.string.add_profile_methods_scan_qr_code)))
        if (group != null && group.isSubscription) {
            add(
                CouiMenuItem(
                    value = { SubscriptionClient.refreshGroup(group.id, true) },
                    text = stringResource(R.string.grp_update_subscription),
                ),
            )
        }
        if (group != null) {
            add(
                CouiMenuItem(
                    value = {
                        val started = TestSessionClient.startGroup(TestSpec.KIND_URL, group.id)
                        if (!started) {
                            Toast.makeText(context, R.string.profiles_test_busy, Toast.LENGTH_SHORT).show()
                        }
                    },
                    text = stringResource(R.string.grp_test_all),
                ),
            )
        }
    }

    CouiPage(
        title = stringResource(R.string.menu_configuration),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        isRefreshing = refreshing,
        onRefresh = {
            val g = group
            if (g != null && TestSessionClient.startGroup(TestSpec.KIND_URL, g.id)) {
                refreshing = true
            } else if (g != null) {
                Toast.makeText(context, R.string.profiles_test_busy, Toast.LENGTH_SHORT).show()
            }
        },
        actions = {
            Box {
                IconButton(onClick = { addMenu = true }) {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = KitIcons.Add,
                        contentDescription = stringResource(R.string.add_profile),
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
                    headerText = group?.displayName() ?: stringResource(R.string.menu_configuration),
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
                        runOnDefaultDispatcher { ProfileManager.deleteProfile(target.groupId, target.id) }
                    },
                    onDismiss = { deleteTarget = null },
                )
            }
        },
    ) {
        if (groups.size > 1) {
            item(key = "tabs") {
                ChipTabRow(
                    tabs = groups.map { it.displayName() },
                    selectedTabIndex = groupIndex,
                    onTabSelected = { index ->
                        groupIndex = index
                        groups.getOrNull(index)?.let { GroupRepo.setCurrent(it.id) }
                    },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }

        item(key = "cat-nodes") { PreferenceCategory(title = stringResource(R.string.menu_configuration)) }

        if (profiles.isEmpty()) {
            item(key = "empty") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    EmptyState(
                        title = stringResource(
                            if (group?.isSubscription == true) R.string.profiles_empty_subscription else R.string.profiles_empty,
                        ),
                        subtitle = stringResource(
                            if (group?.isSubscription == true) {
                                R.string.profiles_empty_subscription_hint
                            } else {
                                R.string.profiles_empty_hint
                            },
                        ),
                        actionText = stringResource(R.string.add_profile),
                        onActionClick = onAdd,
                    )
                }
            }
        } else {
            item(key = "nodes") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        profiles.forEachIndexed { index, profile ->
                            item(key = "p-${profile.id}") {
                                val swipeState = rememberSwipeActionItemState()
                                val editLabel = stringResource(R.string.edit)
                                SwipeActionItem(
                                    actions = listOf(
                                        SwipeAction(label = editLabel),
                                    ),
                                    onActionClick = { i ->
                                        scope.launch { swipeState.close() }
                                        if (i == 0) onEdit(profile)
                                    },
                                    state = swipeState,
                                    onDelete = { deleteTarget = profile },
                                    deleteContentDescription = stringResource(R.string.delete),
                                ) {
                                    RadioButtonPreference(
                                        title = profile.displayName(),
                                        selected = profile.id == selectedId,
                                        onClick = {
                                            if (profile.id != selectedId) ServiceBridge.switchProfile(profile.id)
                                        },
                                        summary = profileSummary(context, profile),
                                        // The protocol as the official tag beside the radio; the running marker
                                        // is an icon in the same row instead of a text glyph in the summary.
                                        startAction = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                TagView(text = profile.displayType())
                                                if (profile.id == runningId) {
                                                    Spacer(Modifier.width(4.dp))
                                                    Icon(
                                                        modifier = Modifier.size(12.dp),
                                                        imageVector = KitIcons.Play,
                                                        contentDescription = null,
                                                        tint = KitColors.accent(),
                                                    )
                                                }
                                            }
                                        },
                                        endActions = {
                                            IconButton(onClick = { onEdit(profile) }) {
                                                Icon(
                                                    modifier = Modifier.size(24.dp),
                                                    imageVector = KitIcons.Edit,
                                                    contentDescription = stringResource(R.string.edit),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "shell_tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
    }
}

/** The row's second line: address · latency (the desktop's result line, condensed; the type is the tag). */
private fun profileSummary(context: android.content.Context, profile: ProxyEntity): String {
    val parts = ArrayList<String>()
    val address = profile.displayAddress()
    if (address.isNotEmpty()) parts += address
    val latency = profile.latency
    when {
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> parts += context.getString(R.string.test_connect_ok)
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> parts += context.getString(R.string.test_unknown)
        latency < 0 -> parts += context.getString(R.string.unavailable)
        latency > 0 -> parts += "$latency ms"
    }
    return parts.joinToString(" · ")
}
