package io.nekohasekai.sagernet.coui.page

import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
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
    val profiles = remember(dataVersion, draftsRevision) { RouteManager.usable() }
    val currentId = remember(dataVersion, draftsRevision) { DataStore.currentRouteId }
    var deleteTarget by remember { mutableStateOf<RouteProfile?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    CouiPage(
        title = stringResource(R.string.menu_route),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        actions = {
            IconButton(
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
                                        Toast.makeText(
                                            context,
                                            context.resources.getQuantityString(
                                                R.plurals.route_rule_sets_refreshed, result.updated, result.updated,
                                            ),
                                            Toast.LENGTH_SHORT,
                                        ).show()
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
            ) {
                Icon(
                    imageVector = COUIIcons.Refresh,
                    contentDescription = stringResource(R.string.route_rule_sets_title),
                )
            }
            IconButton(onClick = { onRouteTester(0L) }) {
                Icon(
                    imageVector = COUIIcons.Stopwatch,
                    contentDescription = stringResource(R.string.route_tester),
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onEdit(0L) }) {
                Icon(imageVector = COUIIcons.Add, contentDescription = stringResource(R.string.route_new))
            }
        },
        overlays = {
            val msg = error
            if (msg != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.route_profile_title),
                    summary = msg,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = { error = null },
                    onDismiss = { error = null },
                )
            }
            val target = deleteTarget
            if (target != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.delete),
                    summary = target.name,
                    confirmText = stringResource(R.string.delete),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        deleteTarget = null
                        if (!busy) {
                            busy = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { RouteManager.delete(target.id) }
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
                    onDismiss = { deleteTarget = null },
                )
            }
        },
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.route_profile)) }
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
                                // The radio switches the active profile; this opens the editor. Without it the
                                // current profile's row did nothing and its rules could not be edited.
                                endActions = {
                                    IconButton(onClick = { onRouteTester(profile.id) }) {
                                        Icon(
                                            imageVector = COUIIcons.Stopwatch,
                                            contentDescription = stringResource(R.string.route_tester),
                                        )
                                    }
                                    IconButton(onClick = { onEdit(profile.id) }) {
                                        Icon(
                                            imageVector = COUIIcons.Edit,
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
