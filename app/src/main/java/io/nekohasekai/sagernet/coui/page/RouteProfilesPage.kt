package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.FloatingActionButton
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Stopwatch
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.ui.route.RouteQuickSwitch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Routing profiles: the list with the active one marked, tap to switch (RouteQuickSwitch), edit / new via the
 * upstream route editor (COUI-themed), and the per-app proxy entry.
 */
@Composable
fun RouteProfilesPage(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onPerApp: () -> Unit,
    modifier: Modifier = Modifier,
    onRouteTester: (Long) -> Unit = {},
) {
    val dataVersion = rememberDataVersion()
    val draftsRevision by RouteDrafts.revision.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val serviceState = rememberServiceState()
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<RouteProfile>>(emptyList()) }
    var currentId by remember { mutableLongStateOf(-1L) }
    var loaded by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    var deleteTarget by remember { mutableStateOf<RouteProfile?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(dataVersion, draftsRevision, refreshKey) {
        val result = withContext(Dispatchers.IO) {
            runCatching { RouteManager.usable() to DataStore.currentRouteId }
        }
        result.onSuccess { (list, current) ->
            profiles = list
            currentId = current
            loaded = true
        }.onFailure { e ->
            Logs.w(e)
            error = e.message ?: e.toString()
            loaded = true
        }
    }

    LaunchedEffect(error) {
        val message = error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        error = null
    }

    CouiPage(
        title = stringResource(R.string.menu_route),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbarHostState,
        // Keep the last card clear of the 56dp FAB and its 16dp gap.
        bottomInset = 72.dp,
        actions = {
            CouiCircleAction(
                icon = COUIIcons.Refresh,
                contentDescription = stringResource(R.string.route_rule_sets_title),
                enabled = !refreshing,
                onClick = {
                    if (!refreshing) {
                        val notRunning = context.getString(R.string.route_rule_sets_not_running)
                        if (serviceState != BaseService.State.Connected) {
                            error = notRunning
                        } else {
                            refreshing = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) { ServiceBridge.updateRuleSets() }
                                    val message = result.error
                                    if (message.isEmpty()) {
                                        snackbarHostState.showSnackbar(
                                            context.resources.getQuantityString(
                                                R.plurals.route_rule_sets_refreshed, result.updated, result.updated,
                                            )
                                        )
                                    } else {
                                        error = if (message == "not connected" || message == "not running") {
                                            notRunning
                                        } else {
                                            message
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    error = e.message ?: e.toString()
                                } finally {
                                    refreshing = false
                                }
                            }
                        }
                    }
                },
            )
            CouiCircleAction(
                icon = COUIIcons.Stopwatch,
                contentDescription = stringResource(R.string.route_tester),
                onClick = { onRouteTester(0L) },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onEdit(0L) }) {
                Icon(imageVector = COUIIcons.Add, contentDescription = stringResource(R.string.route_new))
            }
        },
        overlays = {
            val target = deleteTarget
            if (target != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.delete),
                    summary = target.name.ifBlank { "#${target.id}" },
                    confirmText = stringResource(R.string.delete),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        deleteTarget = null
                        if (!busy) {
                            busy = true
                            scope.launch {
                                try {
                                    val deleted = withContext(Dispatchers.IO) { RouteManager.delete(target.id) }
                                    busy = false
                                    if (!deleted) {
                                        error = context.getString(R.string.route_delete_last)
                                    } else {
                                        refreshKey++
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    busy = false
                                    error = e.message ?: e.toString()
                                }
                            }
                        }
                    },
                    onDismiss = { deleteTarget = null },
                )
            }
        },
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.route_profile)) }
        if (!loaded) {
            item(key = "loading") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "loading-row") {
                            io.github.suqi8.coui.kmp.basic.BasicComponent(title = stringResource(R.string.coui_loading))
                        }
                    }
                }
            }
            return@CouiPage
        }
        item(key = "list") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    profiles.forEach { profile ->
                        item(key = "r-${profile.id}") {
                            RadioButtonPreference(
                                title = profile.name.ifBlank { "#${profile.id}" },
                                selected = profile.id == currentId,
                                onClick = {
                                    if (!busy && profile.id != currentId) {
                                        busy = true
                                        scope.launch {
                                            try {
                                                RouteQuickSwitch.switchTo(profile.id)
                                                busy = false
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                Logs.w(e)
                                                busy = false
                                                error = e.message ?: e.toString()
                                            }
                                        }
                                    }
                                },
                                summary = pluralStringResource(R.plurals.route_item_rules, profile.rules.size, profile.rules.size),
                                // The radio switches the active profile; delete and edit live on the row so the
                                // route list needs no hidden gestures.
                                endActions = {
                                    CouiCircleAction(
                                        icon = COUIIcons.Delete,
                                        contentDescription = stringResource(R.string.delete),
                                        enabled = profiles.size > 1 && !busy,
                                        onClick = { deleteTarget = profile },
                                    )
                                    CouiCircleAction(
                                        icon = COUIIcons.Edit,
                                        contentDescription = stringResource(R.string.edit),
                                        enabled = !busy,
                                        onClick = { onEdit(profile.id) },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
        item(key = "cat-app") { PreferenceCategory(title = stringResource(R.string.proxied_apps)) }
        item(key = "perapp") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "perapp-row") {
                        ArrowPreference(title = stringResource(R.string.proxied_apps), onClick = onPerApp)
                    }
                }
            }
        }
    }
}
