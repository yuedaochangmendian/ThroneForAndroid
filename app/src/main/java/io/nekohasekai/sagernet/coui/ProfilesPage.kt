package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.ui.test.TestSessionClient
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SwipeAction
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.basic.rememberSwipeActionItemState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.ui.test.RowPhase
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
            IconButton(onClick = { addMenu = true }) {
                Icon(imageVector = COUIIcons.Add, contentDescription = stringResource(R.string.add_profile))
            }
        },
        overlays = {
            if (addMenu) {
                val items = ArrayList<String>()
                val summaries = ArrayList<String?>()
                val callbacks = ArrayList<() -> Unit>()
                // The button used to be the protocol picker; keep that reachable now that it is a menu.
                items.add(stringResource(R.string.add_profile))
                summaries.add(null)
                callbacks.add(onAdd)
                items.add(stringResource(R.string.import_clipboard))
                summaries.add(null)
                callbacks.add(onImportClipboard)
                items.add(stringResource(R.string.import_url))
                summaries.add(null)
                callbacks.add(onImportUrl)
                items.add(stringResource(R.string.import_file))
                summaries.add(null)
                callbacks.add(onImportFile)
                items.add(stringResource(R.string.add_profile_methods_scan_qr_code))
                summaries.add(null)
                callbacks.add(onScan)
                if (group != null && group.isSubscription) {
                    items.add(stringResource(R.string.grp_update_subscription))
                    summaries.add(group.url)
                    callbacks.add { SubscriptionClient.refreshGroup(group.id, true) }
                }
                if (group != null) {
                    items.add(stringResource(R.string.grp_test_all))
                    summaries.add(null)
                    callbacks.add {
                        val started = TestSessionClient.startGroup(TestSpec.KIND_URL, group.id)
                        if (!started) {
                            Toast.makeText(context, R.string.profiles_test_busy, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                CouiChoiceDialog(
                    show = true,
                    title = group?.displayName() ?: stringResource(R.string.menu_configuration),
                    items = items,
                    summaries = summaries,
                    onPick = { i ->
                        addMenu = false
                        callbacks.getOrNull(i)?.invoke()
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
                    CardListGroup {
                        item(key = "empty-row") {
                            ArrowPreference(
                                title = stringResource(R.string.add_profile),
                                onClick = onAdd,
                            )
                        }
                    }
                }
            }
        } else {
            item(key = "nodes") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        profiles.forEachIndexed { index, profile ->
                            item(key = "p-${profile.id}") {
                                val rowColor = COUITheme.colorScheme.cardBackground
                                val swipeState = rememberSwipeActionItemState()
                                val editLabel = stringResource(R.string.edit)
                                val row = testState.rows[profile.id]
                                val testing = row != null && row.phase != RowPhase.DONE
                                SwipeActionItem(
                                    actions = listOf(
                                        SwipeAction(label = editLabel, color = COUITheme.colorScheme.primary),
                                    ),
                                    onActionClick = { i ->
                                        scope.launch { swipeState.close() }
                                        if (i == 0) onEdit(profile)
                                    },
                                    state = swipeState,
                                    onDelete = { deleteTarget = profile },
                                    deleteContentDescription = stringResource(R.string.delete),
                                ) {
                                    // The reference list's row: name over protocol · address, the latency
                                    // capsule and a chevron on the end, the selected row outlined. Editing
                                    // lives in the swipe menu; tapping the row switches, the pill re-tests.
                                    BasicComponent(
                                        modifier = Modifier
                                            .background(rowColor)
                                            .selectedNodeOutline(profile.id == selectedId),
                                        title = if (profile.id == runningId) "▶ " + profile.displayName() else profile.displayName(),
                                        summary = nodeSubtitle(profile),
                                        onClick = {
                                            if (profile.id != selectedId) ServiceBridge.switchProfile(profile.id)
                                        },
                                        endActions = {
                                            LatencyPill(
                                                latency = if (row != null && row.phase == RowPhase.DONE) row.latency else profile.latency,
                                                error = row?.error?.takeIf { it.isNotEmpty() } ?: profile.testError,
                                                testing = testing,
                                                onClick = {
                                                    TestSessionClient.startProfiles(
                                                        TestSpec.KIND_URL, listOf(profile.id), profile.groupId,
                                                    )
                                                },
                                            )
                                            Icon(
                                                imageVector = COUIIcons.ChevronForward,
                                                contentDescription = null,
                                                tint = COUITheme.colorScheme.labelSecondary,
                                            )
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

/** The row's second line: protocol · address (the reference list's subtitle; the latency lives in the pill). */
private fun nodeSubtitle(profile: ProxyEntity): String {
    val parts = ArrayList<String>()
    val type = profile.displayType()
    if (type.isNotEmpty()) parts += type
    val address = profile.displayAddress()
    if (address.isNotEmpty()) parts += address
    return parts.joinToString(" · ")
}
