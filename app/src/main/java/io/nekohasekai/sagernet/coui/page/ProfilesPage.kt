package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.background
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.rememberSwipeActionItemState
import io.github.suqi8.coui.kmp.basic.SwipeAction
import io.github.suqi8.coui.kmp.basic.SwipeActionItem
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Stopwatch
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.coui.state.noServiceChecksEnabled
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.rememberSelectionVersion
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CompoundTestPlanDialog
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.NodeCardRow
import io.nekohasekai.sagernet.coui.ui.ServiceCheckResultsDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.profiles.ProfileTests
import io.nekohasekai.sagernet.ui.test.CompoundPlan
import io.nekohasekai.sagernet.ui.test.RowPhase
import io.nekohasekai.sagernet.ui.test.TestSessionClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class ServicePrompt(
    val message: String,
    val confirmText: Int,
    val cancelText: Int?,
    val openServices: Boolean = false,
    val action: (() -> Unit)? = null,
)

private class CompoundRequest(
    val groupId: Long,
    val profileIds: List<Long>?,
    val count: Int,
)

private enum class ClearKind { TRAFFIC, TEST_RESULTS }

private class ClearRequest(
    val kind: ClearKind,
    val ids: List<Long>,
    val name: String,
)

/**
 * The profiles page: group chip tabs over the member list, the running profile marked, tap to switch,
 * swipe left to edit / remove, pull down to URL-test the group. Selection writes through the same
 * [ServiceBridge.switchProfile] the notification's switch action uses. Used as the 配置 tab
 * (`onBack == null`) and as a pushed page.
 */
@Composable
fun ProfilesPage(
    onEdit: (ProxyEntity) -> Unit,
    onAdd: () -> Unit,
    onImportClipboard: () -> Unit,
    onImportUrl: () -> Unit,
    onImportFile: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    bottomInset: Dp = 0.dp,
    onBackdrop: ((LayerBackdrop?) -> Unit)? = null,
    onOpenTestPanel: () -> Unit = {},
    onOpenServiceChecks: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val dataVersion = rememberDataVersion()
    val selectionVersion = rememberSelectionVersion()
    val serviceState = rememberServiceState()
    // :bg writes latency straight to the DAO without bumping the data version; a finished row is picked up from
    // the test session's DONE rows below instead of invalidating the whole list on every session snapshot.
    val testState by TestSessionClient.state.collectAsStateWithLifecycle()

    var groups by remember { mutableStateOf<List<ProxyGroup>>(emptyList()) }
    var selectedGroupId by remember { mutableStateOf<Long?>(null) }
    var groupsLoaded by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf<List<ProxyEntity>>(emptyList()) }
    var profilesGroupId by remember { mutableStateOf<Long?>(null) }
    var profilesLoaded by remember { mutableStateOf(false) }
    var selectedId by remember { mutableLongStateOf(-1L) }
    var runningId by remember { mutableLongStateOf(-1L) }
    var deleteTarget by remember { mutableStateOf<ProxyEntity?>(null) }
    var addMenu by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }
    var rowMenuProfile by remember { mutableStateOf<ProxyEntity?>(null) }
    var servicePrompt by remember { mutableStateOf<ServicePrompt?>(null) }
    var compoundRequest by remember { mutableStateOf<CompoundRequest?>(null) }
    var serviceResultTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var clearRequest by remember { mutableStateOf<ClearRequest?>(null) }

    LaunchedEffect(dataVersion, selectionVersion, retryKey) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val all = GroupRepo.all()
                val current = GroupRepo.currentId()
                all to current
            }
        }
        loaded.onSuccess { (all, current) ->
            loadError = null
            groups = all
            groupsLoaded = true
            selectedGroupId = current.takeIf { id -> all.any { it.id == id } }
                ?: selectedGroupId?.takeIf { id -> all.any { it.id == id } }
                ?: all.firstOrNull()?.id
        }.onFailure { e ->
            loadError = e.readableMessage
        }
    }
    LaunchedEffect(selectedGroupId, dataVersion, retryKey) {
        val gid = selectedGroupId
        if (gid == null || gid <= 0L) {
            profiles = emptyList()
            profilesGroupId = null
            profilesLoaded = true
            return@LaunchedEffect
        }
        // Keep the existing rows mounted while reloading the same group: swapping the list for a
        // loading item shortens the LazyColumn and resets its scroll position to the top.
        val sameGroup = profilesGroupId == gid
        if (!sameGroup) profilesLoaded = false
        val loaded = withContext(Dispatchers.IO) {
            runCatching { SagerDatabase.proxyDao.getByGroup(gid) }
        }
        if (selectedGroupId == gid) {
            loaded.onSuccess { members ->
                profiles = members
                profilesGroupId = gid
                profilesLoaded = true
                if (loadError != null) loadError = null
            }.onFailure { e ->
                if (!sameGroup) {
                    profiles = emptyList()
                    profilesGroupId = gid
                }
                profilesLoaded = true
                loadError = e.readableMessage
            }
        }
    }
    LaunchedEffect(dataVersion, selectionVersion, serviceState) {
        val values = withContext(Dispatchers.IO) {
            runCatching { DataStore.selectedProxy to ProfileManager.runningProfileId() }.getOrNull()
        }
        if (values != null) {
            selectedId = values.first
            runningId = values.second
        }
    }
    // Refresh only the finished test rows when a session snapshot changes (no whole-table reload).
    val doneRows = remember(testState.rows) {
        testState.rows.filterValues { it.phase == RowPhase.DONE }
    }
    LaunchedEffect(doneRows, profilesGroupId) {
        val gid = profilesGroupId ?: return@LaunchedEffect
        if (doneRows.isEmpty()) return@LaunchedEffect
        val memberIds = profiles.mapTo(HashSet(profiles.size * 2)) { it.id }
        val ids = doneRows.keys.filter { it in memberIds }
        if (ids.isEmpty()) return@LaunchedEffect
        val fresh = withContext(Dispatchers.IO) {
            runCatching { ProfileManager.getProfiles(ids) }.getOrNull()
        } ?: return@LaunchedEffect
        if (profilesGroupId != gid) return@LaunchedEffect
        val freshMap = fresh.associateBy { it.id }
        val updated = profiles.map { profile -> freshMap[profile.id] ?: profile }
        if (updated != profiles) profiles = updated
    }

    fun showBusy() {
        scope.launch { snackbar.showSnackbar(context.getString(R.string.profiles_test_busy)) }
    }

    fun clearTraffic(ids: List<Long>) {
        if (ids.isEmpty()) return
        val array = ids.toLongArray()
        scope.launch {
            try {
                val failure = ServiceBridge.resetTraffic(array)
                when {
                    failure == null -> withContext(Dispatchers.IO) { ProfileManager.resetTraffic(array) }
                    failure.isNotEmpty() -> error(failure)
                }
                retryKey++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                snackbar.showSnackbar(e.readableMessage)
            }
        }
    }

    fun clearTestResults(ids: List<Long>) {
        if (ids.isEmpty()) return
        scope.launch {
            try {
                withContext(Dispatchers.IO) { ProfileManager.clearTestResults(ids) }
                retryKey++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                snackbar.showSnackbar(e.readableMessage)
            }
        }
    }

    fun askClearGroup(groupId: Long, name: String, kind: ClearKind) {
        scope.launch {
            val ids = withContext(Dispatchers.IO) {
                runCatching { ProfileManager.memberIds(groupId) }.getOrDefault(emptyList())
            }
            if (ids.isNotEmpty()) clearRequest = ClearRequest(kind, ids, name)
        }
    }

    fun startProfilesTest(
        kind: Int,
        ids: List<Long>,
        groupId: Long,
        plan: CompoundPlan? = null,
        shownKind: Int? = null,
    ) {
        if (ids.isEmpty()) return
        val started = TestSessionClient.startProfiles(kind, ids, groupId, plan)
        if (!started) {
            showBusy()
            return
        }
        if (shownKind != null) ProfileTests.showTestedColumn(shownKind, groupId)
        onOpenTestPanel()
    }

    fun startGroupTest(kind: Int, gid: Long) {
        val started = TestSessionClient.startGroup(kind, gid)
        if (!started) {
            showBusy()
            return
        }
        ProfileTests.showTestedColumn(kind, gid)
        onOpenTestPanel()
    }

    fun confirmServiceTest(count: Int, start: () -> Boolean, onStarted: () -> Unit) {
        scope.launch {
            val nothingSelected = noServiceChecksEnabled()
            when {
                nothingSelected -> servicePrompt = ServicePrompt(
                    message = context.getString(R.string.service_check_none_selected),
                    confirmText = R.string.service_check_services,
                    cancelText = android.R.string.cancel,
                    openServices = true,
                )

                count > TestSpec.SERVICE_MAX_PROFILES -> servicePrompt = ServicePrompt(
                    message = context.getString(R.string.service_check_too_many, TestSpec.SERVICE_MAX_PROFILES),
                    confirmText = android.R.string.ok,
                    cancelText = null,
                )

                count > TestSpec.SERVICE_CONFIRM_ABOVE -> servicePrompt = ServicePrompt(
                    message = context.getString(R.string.service_check_confirm, count),
                    confirmText = R.string.profiles_test_start,
                    cancelText = android.R.string.cancel,
                    action = { if (start()) onStarted() else showBusy() },
                )

                else -> if (start()) onStarted() else showBusy()
            }
        }
    }

    fun openGroupServiceTest(gid: Long) {
        scope.launch {
            val count = withContext(Dispatchers.IO) {
                runCatching { ProfileManager.memberIds(gid).size }.getOrDefault(0)
            }
            confirmServiceTest(count, { TestSessionClient.startGroup(TestSpec.KIND_SERVICE, gid) }) {
                onOpenTestPanel()
            }
        }
    }

    fun openGroupCompound(gid: Long) {
        scope.launch {
            val count = withContext(Dispatchers.IO) {
                runCatching { ProfileManager.memberIds(gid).size }.getOrDefault(0)
            }
            compoundRequest = CompoundRequest(gid, null, count)
        }
    }

    fun openProfileServiceTest(profile: ProxyEntity) {
        confirmServiceTest(1, {
            TestSessionClient.startProfiles(TestSpec.KIND_SERVICE, listOf(profile.id), profile.groupId)
        }) {
            ProfileTests.showTestedColumn(TestSpec.KIND_SERVICE, profile.groupId)
            onOpenTestPanel()
        }
    }

    val groupIndex = if (groups.isEmpty()) 0 else groups.indexOfFirst { it.id == selectedGroupId }.let { if (it < 0) 0 else it }
    val group = groups.getOrNull(groupIndex)
    // The pull gesture tests the group; the spinner follows the session, not the fire-and-forget call.
    val testing = testState.running
    var refreshing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(refreshing, testing) {
        if (refreshing && !testing) {
            // The session publishes its running state synchronously on start; a beat later it is
            // still false only when the test already finished (or never started).
            kotlinx.coroutines.delay(400)
            refreshing = false
        }
    }

    CouiPage(
        title = stringResource(R.string.menu_configuration),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        onBackdrop = onBackdrop,
        snackbarHostState = snackbar,
        bottomInset = bottomInset,
        isRefreshing = refreshing,
        onRefresh = {
            val g = group
            if (g != null && TestSessionClient.startGroup(TestSpec.KIND_URL, g.id)) {
                ProfileTests.showTestedColumn(TestSpec.KIND_URL, g.id)
                refreshing = true
                onOpenTestPanel()
            } else if (g != null) {
                showBusy()
            }
        },
        actions = {
            IconButton(onClick = { onOpenTestPanel() }) {
                Icon(
                    imageVector = COUIIcons.Stopwatch,
                    contentDescription = stringResource(R.string.profiles_test),
                )
            }
            IconButton(onClick = { addMenu = true }) {
                Icon(imageVector = COUIIcons.Add, contentDescription = stringResource(R.string.add_profile))
            }
        },
        overlays = {
            if (addMenu) {
                val items = ArrayList<String>()
                val summaries = ArrayList<String?>()
                val callbacks = ArrayList<() -> Unit>()
                fun add(label: String, summary: String?, action: () -> Unit) {
                    items.add(label)
                    summaries.add(summary)
                    callbacks.add(action)
                }
                // The button used to be the protocol picker; keep that reachable now that it is a menu.
                add(stringResource(R.string.add_profile), null, onAdd)
                add(stringResource(R.string.import_clipboard), null, onImportClipboard)
                add(stringResource(R.string.import_url), null, onImportUrl)
                add(stringResource(R.string.import_file), null, onImportFile)
                add(stringResource(R.string.add_profile_methods_scan_qr_code), null, onScan)
                if (group != null && group.isSubscription) {
                    add(stringResource(R.string.grp_update_subscription), group.url) {
                        SubscriptionClient.refreshGroup(group.id, true)
                    }
                }
                if (group != null) {
                    val gid = group.id
                    val gname = group.displayName()
                    add(stringResource(R.string.grp_test_all), null) { startGroupTest(TestSpec.KIND_URL, gid) }
                    add(stringResource(R.string.profiles_test_ip), null) { startGroupTest(TestSpec.KIND_IP, gid) }
                    add(stringResource(R.string.service_check), null) { openGroupServiceTest(gid) }
                    add(stringResource(R.string.compound_test), null) { openGroupCompound(gid) }
                    add(stringResource(R.string.clear_traffic_statistics), null) {
                        askClearGroup(gid, gname, ClearKind.TRAFFIC)
                    }
                    add(stringResource(R.string.connection_test_clear_results), null) {
                        askClearGroup(gid, gname, ClearKind.TEST_RESULTS)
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
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { ProfileManager.deleteProfile(target.groupId, target.id) }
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
            val menuProfile = rowMenuProfile
            if (menuProfile != null) {
                val menuItems = ArrayList<String>()
                val menuActions = ArrayList<() -> Unit>()
                fun addMenu(label: String, action: () -> Unit) {
                    menuItems.add(label)
                    menuActions.add(action)
                }
                addMenu(stringResource(R.string.profiles_test_url)) {
                    startProfilesTest(TestSpec.KIND_URL, listOf(menuProfile.id), menuProfile.groupId)
                }
                addMenu(stringResource(R.string.profiles_test_ip)) {
                    startProfilesTest(TestSpec.KIND_IP, listOf(menuProfile.id), menuProfile.groupId)
                }
                addMenu(stringResource(R.string.service_check)) { openProfileServiceTest(menuProfile) }
                addMenu(stringResource(R.string.compound_test)) {
                    compoundRequest = CompoundRequest(menuProfile.groupId, listOf(menuProfile.id), 1)
                }
                if (menuProfile.serviceChecks.isNotEmpty()) {
                    addMenu(stringResource(R.string.service_check_results)) {
                        serviceResultTarget = menuProfile.displayName() to menuProfile.serviceChecks
                    }
                }
                addMenu(stringResource(R.string.clear_traffic_statistics)) {
                    clearRequest = ClearRequest(ClearKind.TRAFFIC, listOf(menuProfile.id), menuProfile.displayName())
                }
                addMenu(stringResource(R.string.connection_test_clear_results)) {
                    clearRequest = ClearRequest(ClearKind.TEST_RESULTS, listOf(menuProfile.id), menuProfile.displayName())
                }
                addMenu(stringResource(R.string.edit)) { onEdit(menuProfile) }
                addMenu(stringResource(R.string.delete)) { deleteTarget = menuProfile }
                CouiChoiceDialog(
                    show = true,
                    title = menuProfile.displayName(),
                    items = menuItems,
                    onPick = { index ->
                        rowMenuProfile = null
                        menuActions.getOrNull(index)?.invoke()
                    },
                    onDismiss = { rowMenuProfile = null },
                )
            }
            val prompt = servicePrompt
            if (prompt != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.service_check),
                    summary = prompt.message,
                    confirmText = stringResource(prompt.confirmText),
                    cancelText = prompt.cancelText?.let { stringResource(it) },
                    onConfirm = {
                        servicePrompt = null
                        if (prompt.openServices) onOpenServiceChecks() else prompt.action?.invoke()
                    },
                    onDismiss = { servicePrompt = null },
                )
            }
            val compound = compoundRequest
            if (compound != null) {
                CompoundTestPlanDialog(
                    onDismiss = { compoundRequest = null },
                    onStart = { plan ->
                        compoundRequest = null
                        if (plan.services && !plan.url && compound.count > TestSpec.SERVICE_MAX_PROFILES) {
                            servicePrompt = ServicePrompt(
                                message = context.getString(
                                    R.string.service_check_too_many, TestSpec.SERVICE_MAX_PROFILES,
                                ),
                                confirmText = android.R.string.ok,
                                cancelText = null,
                            )
                        } else {
                            val shownKind = if (plan.url) TestSpec.KIND_URL else TestSpec.KIND_SERVICE
                            if (compound.profileIds == null) {
                                val started = TestSessionClient.startGroup(TestSpec.KIND_COMPOUND, compound.groupId, plan)
                                if (started) {
                                    ProfileTests.showTestedColumn(shownKind, compound.groupId)
                                    onOpenTestPanel()
                                } else {
                                    showBusy()
                                }
                            } else {
                                startProfilesTest(
                                    TestSpec.KIND_COMPOUND, compound.profileIds, compound.groupId, plan, shownKind,
                                )
                            }
                        }
                    },
                )
            }
            val resultTarget = serviceResultTarget
            if (resultTarget != null) {
                ServiceCheckResultsDialog(
                    profileName = resultTarget.first,
                    document = resultTarget.second,
                    onDismiss = { serviceResultTarget = null },
                    onOpenServices = { onOpenServiceChecks() },
                )
            }
            val clear = clearRequest
            if (clear != null) {
                val traffic = clear.kind == ClearKind.TRAFFIC
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(
                        if (traffic) R.string.confirm_clear_traffic else R.string.confirm_clear_test_results,
                    ),
                    summary = clear.name,
                    confirmText = stringResource(R.string.confirm_clear),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        clearRequest = null
                        if (traffic) clearTraffic(clear.ids) else clearTestResults(clear.ids)
                    },
                    onDismiss = { clearRequest = null },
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
                        groups.getOrNull(index)?.let { picked ->
                            selectedGroupId = picked.id
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { GroupRepo.setCurrent(picked.id) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    snackbar.showSnackbar(e.readableMessage)
                                }
                            }
                        }
                    },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }

        item(key = "cat-nodes") { PreferenceCategory(title = stringResource(R.string.menu_configuration)) }

        val error = loadError
        if (error != null) {
            item(key = "load-error") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "load-error-row") {
                            BasicComponent(
                                title = stringResource(R.string.coui_update_retry),
                                summary = error,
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
        val busy = error == null && (!groupsLoaded || !profilesLoaded)
        if (busy) {
            item(key = "loading") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "loading-row") {
                            BasicComponent(title = stringResource(R.string.coui_loading))
                        }
                    }
                }
            }
        } else if (profiles.isEmpty()) {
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
            // One lazy item per member: a group of hundreds never composes every row at once.
            items(profiles, key = { profile -> "p-${profile.id}" }) { profile ->
                val rowColor = COUITheme.colorScheme.cardBackground
                val swipeState = rememberSwipeActionItemState()
                val editLabel = stringResource(R.string.edit)
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    CardListGroup {
                        item(key = "p-${profile.id}") {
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
                                NodeCardRow(
                                    modifier = Modifier.background(rowColor),
                                    profile = profile,
                                    selected = profile.id == selectedId,
                                    running = profile.id == runningId,
                                    showTestError = true,
                                    onClick = {
                                        if (profile.id != selectedId) ServiceBridge.switchProfile(profile.id)
                                    },
                                    onEdit = { onEdit(profile) },
                                    onMore = { rowMenuProfile = profile },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
