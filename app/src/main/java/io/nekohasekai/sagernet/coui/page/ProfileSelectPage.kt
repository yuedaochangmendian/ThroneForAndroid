package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.rememberSelectionVersion
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.NodeCardRow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.test.RowPhase
import io.nekohasekai.sagernet.ui.test.TestSessionClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The notification's "switch profile" picker: the groups' members as radio rows, tap to switch through the same
 * [ServiceBridge.switchProfile] the profiles tab uses, then close. The View SwitchActivity's Compose replacement.
 * [onBack] closes without picking (the notification switch entry backs out of the app only after a pick).
 */
@Composable
fun ProfileSelectPage(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = onDone,
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val dataVersion = rememberDataVersion()
    val selectionVersion = rememberSelectionVersion()
    val serviceState = rememberServiceState()
    val testState by TestSessionClient.state.collectAsStateWithLifecycle()

    var groups by remember { mutableStateOf<List<ProxyGroup>>(emptyList()) }
    var selectedGroupId by remember { mutableStateOf<Long?>(null) }
    var groupsLoaded by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf<List<ProxyEntity>>(emptyList()) }
    var profilesGroupId by remember { mutableStateOf<Long?>(null) }
    var profilesLoaded by remember { mutableStateOf(false) }
    var selectedId by remember { mutableLongStateOf(-1L) }
    var runningId by remember { mutableLongStateOf(-1L) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }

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
            runCatching { ProfileManager.members(gid) }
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

    val groupIndex = if (groups.isEmpty()) 0 else groups.indexOfFirst { it.id == selectedGroupId }.let { if (it < 0) 0 else it }

    CouiPage(
        title = stringResource(R.string.select_profile),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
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
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }
        }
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
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.menu_configuration)) }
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
                EmptyState(title = stringResource(R.string.zz_ui_no_profiles_in_group))
            }
        } else {
            // One lazy item per member so a large group does not compose every row at once.
            items(profiles, key = { profile -> "p-${profile.id}" }) { profile ->
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "p-${profile.id}") {
                            NodeCardRow(
                                profile = profile,
                                selected = profile.id == selectedId,
                                running = profile.id == runningId,
                                showTestError = true,
                                onClick = {
                                    if (profile.id != selectedId) ServiceBridge.switchProfile(profile.id)
                                    onDone()
                                },
                            )
                        }
                    }
                }
            }
        }
        item(key = "tail") { Spacer(Modifier.height(24.dp)) }
    }
}
