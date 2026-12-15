package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.ui.route.RouteQuickSwitch
import com.itos.coui.icon.Icon
import io.nekohasekai.sagernet.coui.kit.ArrowPreference
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.IconButton
import io.nekohasekai.sagernet.coui.kit.KitFab
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.RadioButtonPreference
import io.nekohasekai.sagernet.coui.kit.SwipeActionItem
import io.nekohasekai.sagernet.coui.kit.rememberSwipeActionItemState
import kotlinx.coroutines.launch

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
) {
    val context = LocalContext.current
    val dataVersion = rememberDataVersion()
    val draftsRevision by RouteDrafts.revision.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val profiles = remember(dataVersion, draftsRevision) { RouteManager.usable() }
    val currentId = remember(dataVersion, draftsRevision) { DataStore.currentRouteId }
    var deleteTarget by remember { mutableStateOf<RouteProfile?>(null) }

    CouiPage(
        title = stringResource(R.string.menu_route),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        floatingActionButton = {
            KitFab(onClick = { onEdit(0L) }) {
                Icon(
                    modifier = Modifier.size(24.dp),
                    imageVector = KitIcons.Add,
                    contentDescription = stringResource(R.string.route_new),
                )
            }
        },
        overlays = {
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
                        runOnDefaultDispatcher { RouteManager.delete(target.id) }
                    },
                    onDismiss = { deleteTarget = null },
                )
            }
        },
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.route_profiles)) }
        if (profiles.isEmpty()) {
            item(key = "empty") {
                Card(modifier = Modifier.padding(horizontal = 16.dp)) {
                    EmptyState(
                        icon = KitIcons.Route,
                        title = stringResource(R.string.route_profiles),
                    )
                }
            }
        } else {
            item(key = "list") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        profiles.forEach { profile ->
                            item(key = "r-${profile.id}") {
                                val swipeState = rememberSwipeActionItemState()
                                SwipeActionItem(
                                    actions = emptyList(),
                                    onActionClick = {},
                                    state = swipeState,
                                    onDelete = { deleteTarget = profile },
                                    deleteContentDescription = stringResource(R.string.delete),
                                ) {
                                    RadioButtonPreference(
                                        title = profile.name.ifBlank { "#${profile.id}" },
                                        selected = profile.id == currentId,
                                        onClick = {
                                            if (profile.id != currentId) {
                                                scope.launch { RouteQuickSwitch.switchTo(profile.id) }
                                            }
                                        },
                                        summary = androidx.compose.ui.res.pluralStringResource(R.plurals.route_item_rules, profile.rules.size, profile.rules.size),
                                        // The radio switches the active profile; this opens the editor. Without it the
                                        // current profile's row did nothing and its rules could not be edited.
                                        endActions = {
                                            IconButton(onClick = { onEdit(profile.id) }) {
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
        item(key = "perapp") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "perapp-row") {
                        ArrowPreference(title = stringResource(R.string.proxied_apps), onClick = onPerApp)
                    }
                }
            }
        }
        item(key = "fab-tail") { Spacer(Modifier.height(96.dp)) }
    }
}
