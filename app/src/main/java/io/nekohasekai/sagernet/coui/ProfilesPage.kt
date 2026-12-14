package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import kotlinx.coroutines.launch

/**
 * The profiles page: group tabs over the member list, the running profile marked, tap to switch,
 * the subscription card on top when the group is one. Selection writes through the same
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

    CouiPage(
        title = stringResource(R.string.menu_configuration),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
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
                TabRow(
                    tabs = groups.map { it.displayName() },
                    selectedTabIndex = groupIndex,
                    onTabSelected = { index ->
                        groupIndex = index
                        groups.getOrNull(index)?.let { GroupRepo.setCurrent(it.id) }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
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
                                RadioButtonPreference(
                                    title = profile.displayName(),
                                    selected = profile.id == selectedId,
                                    onClick = {
                                        if (profile.id != selectedId) ServiceBridge.switchProfile(profile.id)
                                    },
                                    summary = profileSummary(context, profile, profile.id == runningId),
                                    // The radio selects; this edits. Without it the selected profile's row did
                                    // nothing and the protocol editor was unreachable from the list.
                                    endActions = {
                                        IconButton(onClick = { onEdit(profile) }) {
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
        }

        item(key = "shell_tail") { Spacer(Modifier.height(bottomInset + 24.dp)) }
    }
}

/** The row's second line: type · address · latency (the desktop's result line, condensed). */
private fun profileSummary(context: android.content.Context, profile: ProxyEntity, running: Boolean): String {
    val parts = ArrayList<String>()
    parts += profile.displayType()
    val address = profile.displayAddress()
    if (address.isNotEmpty()) parts += address
    val latency = profile.latency
    when {
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> parts += context.getString(R.string.test_connect_ok)
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> parts += context.getString(R.string.test_unknown)
        latency < 0 -> parts += context.getString(R.string.unavailable)
        latency > 0 -> parts += "$latency ms"
    }
    if (running) parts += "▶"
    return parts.joinToString(" · ")
}
