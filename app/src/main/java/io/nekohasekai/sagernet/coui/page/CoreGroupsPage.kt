package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.test.TestFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The running core's outbound groups and Clash API mode (Instance.groups / selectOutbound / urlTestGroup /
 * clashMode / clashModeList / setClashMode). A normal generated config has no groups or Clash modes; custom full
 * configs and groups created by them show up here.
 */
@Composable
fun CoreGroupsPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val serviceState = rememberServiceState()
    var groups by remember { mutableStateOf<List<ServiceBridge.CoreOutboundGroup>>(emptyList()) }
    var clash by remember { mutableStateOf(ServiceBridge.ClashModeState("", emptyList(), "")) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(serviceState, refreshKey) {
        loading = true
        if (serviceState != BaseService.State.Connected) {
            groups = emptyList()
            clash = ServiceBridge.ClashModeState("", emptyList(), "")
            error = null
            loading = false
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            val g = ServiceBridge.outboundGroups()
            val c = ServiceBridge.clashModeState()
            g to c
        }
        groups = loaded.first.groups
        clash = loaded.second
        error = loaded.first.error.ifEmpty { loaded.second.error }.ifEmpty { null }
        loading = false
    }

    fun showMessage(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    fun select(group: ServiceBridge.CoreOutboundGroup, item: ServiceBridge.CoreOutboundItem) {
        if (busy || !group.selectable || item.tag == group.selected) return
        busy = true
        scope.launch {
            val failure = withContext(Dispatchers.IO) {
                ServiceBridge.selectCoreOutbound(group.tag, item.tag)
            }
            busy = false
            if (failure.isNotEmpty()) showMessage(failure) else refreshKey++
        }
    }

    fun testGroup(group: ServiceBridge.CoreOutboundGroup) {
        if (busy) return
        busy = true
        scope.launch {
            val failure = withContext(Dispatchers.IO) {
                ServiceBridge.urlTestCoreGroup(group.tag)
            }
            if (failure.isNotEmpty()) {
                busy = false
                showMessage(failure)
                return@launch
            }
            showMessage(context.getString(R.string.core_group_test_started))
            // Poll the group until the core reports fresh latencies (or the timeout passes).
            val before = group.items.associate { it.tag to it.urlTestDelay }
            var waited = 0L
            while (waited < 15000L) {
                delay(500)
                waited += 500
                val updated = withContext(Dispatchers.IO) {
                    runCatching { ServiceBridge.outboundGroups() }.getOrNull()?.groups?.firstOrNull { it.tag == group.tag }
                }
                if (updated != null && updated.items.any { item ->
                        item.urlTestDelay > 0 && item.urlTestDelay != before[item.tag]
                    }
                ) break
            }
            busy = false
            refreshKey++
        }
    }

    CouiPage(
        title = stringResource(R.string.core_groups),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
        actions = {
            IconButton(onClick = { refreshKey++ }) {
                Icon(
                    imageVector = COUIIcons.Refresh,
                    contentDescription = stringResource(R.string.coui_refresh),
                )
            }
        },
    ) {
        if (loading) {
            item(key = "loading") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "loading-row") { BasicComponent(title = stringResource(R.string.coui_loading)) }
                    }
                }
            }
            return@CouiPage
        }
        val failure = error
        if (failure != null) {
            item(key = "error") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "error-row") {
                            BasicComponent(
                                title = stringResource(R.string.coui_update_retry),
                                summary = failure,
                                summaryColor = BasicComponentDefaults.summaryColor(
                                    color = COUITheme.colorScheme.error,
                                ),
                                onClick = { refreshKey++ },
                            )
                        }
                    }
                }
            }
            return@CouiPage
        }
        if (serviceState != BaseService.State.Connected) {
            item(key = "not-running") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "not-running-row") {
                            BasicComponent(
                                title = stringResource(R.string.core_groups),
                                summary = stringResource(R.string.core_group_not_running),
                            )
                        }
                    }
                }
            }
            return@CouiPage
        }
        val hasClash = clash.mode.isNotEmpty() || clash.modes.isNotEmpty()
        if (groups.isEmpty() && !hasClash) {
            item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.core_groups),
                    subtitle = stringResource(R.string.core_groups_empty),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
                )
            }
            return@CouiPage
        }
        if (hasClash) {
            item(key = "cat-clash") { PreferenceCategory(title = stringResource(R.string.clash_mode)) }
            item(key = "clash") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "clash-row") {
                            OverlayDropdownPreference(
                                items = clash.modes,
                                selectedIndex = clash.modes.indexOf(clash.mode),
                                title = stringResource(R.string.clash_mode),
                                summary = if (clash.mode.isEmpty() && clash.modes.isNotEmpty()) {
                                    clash.modes.joinToString(", ")
                                } else {
                                    null
                                },
                                enabled = clash.modes.isNotEmpty() && !busy,
                                onSelectedIndexChange = { index ->
                                    clash.modes.getOrNull(index)?.let { picked ->
                                        if (!busy && picked != clash.mode) {
                                            busy = true
                                            scope.launch {
                                                val failure = withContext(Dispatchers.IO) {
                                                    ServiceBridge.setCoreClashMode(picked)
                                                }
                                                busy = false
                                                if (failure.isNotEmpty()) showMessage(failure) else refreshKey++
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        if (groups.isNotEmpty()) {
            item(key = "cat-groups") { PreferenceCategory(title = stringResource(R.string.core_groups)) }
            groups.forEach { group ->
                item(key = "group-${group.tag}") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            item(key = "head-${group.tag}") {
                                BasicComponent(
                                    title = "${group.tag} · ${group.type}",
                                    summary = stringResource(
                                        R.string.core_group_selected,
                                        group.selected.ifEmpty { "—" },
                                    ),
                                )
                            }
                            group.items.forEach { item ->
                                item(key = "item-${group.tag}-${item.tag}") {
                                    val latency = if (item.urlTestDelay > 0) {
                                        TestFormat.latency(context, item.urlTestDelay)
                                    } else {
                                        null
                                    }
                                    RadioButtonPreference(
                                        title = item.tag,
                                        summary = if (latency == null) item.type else "${item.type} · $latency",
                                        selected = item.tag == group.selected,
                                        onClick = { select(group, item) },
                                    )
                                }
                            }
                            item(key = "test-${group.tag}") {
                                BasicComponent(
                                    title = stringResource(R.string.core_group_test),
                                    summary = group.tag,
                                    enabled = !busy,
                                    onClick = { testGroup(group) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
