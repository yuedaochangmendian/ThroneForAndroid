package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.CouiTextInputDialog
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.root.RootProxyManager
import io.nekohasekai.sagernet.root.RootRuntime
import io.nekohasekai.sagernet.root.RootShell
import io.nekohasekai.sagernet.ui.settings.SettingChecks
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Experimental root capabilities: global HTTP proxy (su/rish), TUN auto_redirect and eBPF (uid 0). */
@Composable
fun RootPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun showMessage(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }
    var rootGlobalProxy by remember { mutableStateOf(DataStore.rootGlobalProxy) }
    var rootAutoRedirect by remember { mutableStateOf(DataStore.rootAutoRedirect) }
    var rootEbpf by remember { mutableStateOf(DataStore.rootEbpf) }
    var rishPath by remember { mutableStateOf(DataStore.rootRishPath) }
    var editRishPath by rememberSaveable { mutableStateOf(false) }
    var availability by remember { mutableStateOf<RootShell.Availability?>(null) }
    var checking by remember { mutableStateOf(true) }
    var probeJob by remember { mutableStateOf<Job?>(null) }
    val probeToken = remember { AtomicLong(0) }

    // A setting change only takes effect on the next connection start; stop a running one so the
    // next tap on connect applies it (the service class may switch between VPN and proxy).
    fun stopForRestart() {
        val running = DataStore.serviceState.canStop
        if (running) {
            ServiceBridge.stop()
            showMessage(context.getString(R.string.root_needs_restart))
        }
        // Rebinding picks up a service-class change (VPN <-> proxy <-> root eBPF) even when idle.
        ServiceBridge.rebind()
    }

    fun probe(force: Boolean, announce: Boolean = false) {
        if (checking && !force) return
        val token = probeToken.incrementAndGet()
        probeJob?.cancel()
        checking = true
        probeJob = scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { RootShell.probe(force) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                RootShell.Availability(RootShell.Kind.NONE, detail = e.readableMessage)
            }
            if (token != probeToken.get()) return@launch
            availability = result
            checking = false
            // A root feature persisted from an earlier session must not stay enabled without the
            // backend it needs: disable and stop the running root connection so the next start is clean.
            // A timed-out probe is inconclusive (e.g. waiting for the su prompt), so do not roll back.
            var rolledBack = false
            if (result.kind != RootShell.Kind.ROOT && !result.timedOut) {
                if (DataStore.rootEbpf) {
                    DataStore.rootEbpf = false
                    rootEbpf = false
                    rolledBack = true
                }
                if (DataStore.rootAutoRedirect) {
                    DataStore.rootAutoRedirect = false
                    rootAutoRedirect = false
                    rolledBack = true
                }
            }
            if (result.kind == RootShell.Kind.NONE && !result.timedOut && DataStore.rootGlobalProxy) {
                DataStore.rootGlobalProxy = false
                rootGlobalProxy = false
                rolledBack = true
            }
            if (rolledBack) {
                if (DataStore.serviceState.canStop) ServiceBridge.stop() else ServiceBridge.rebind()
            }
            if (announce) {
                val message = when (result.kind) {
                    RootShell.Kind.ROOT -> context.getString(R.string.root_status_root)
                    RootShell.Kind.RISH -> context.getString(R.string.root_status_rish)
                    RootShell.Kind.NONE -> context.getString(R.string.root_status_none)
                }
                snackbar.showSnackbar(message)
            }
        }
    }

    /** Gates enabling a root switch on the probed backend; never writes DataStore when unavailable. */
    fun hasAccess(needRoot: Boolean): Boolean {
        if (checking || availability == null) {
            showMessage(context.getString(R.string.root_status_checking))
            return false
        }
        val kind = availability!!.kind
        val ok = if (needRoot) {
            kind == RootShell.Kind.ROOT
        } else {
            kind == RootShell.Kind.ROOT || kind == RootShell.Kind.RISH
        }
        if (!ok) {
            val message = if (kind == RootShell.Kind.RISH) {
                context.getString(R.string.root_status_rish)
            } else {
                context.getString(R.string.root_status_none)
            }
            showMessage(message)
        }
        return ok
    }

    LaunchedEffect(Unit) { probe(force = true) }

    CouiPage(
        title = stringResource(R.string.root_page_title),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
        overlays = {
            if (editRishPath) {
                CouiTextInputDialog(
                    title = stringResource(R.string.root_rish_path_title),
                    initial = rishPath,
                    summary = stringResource(R.string.root_rish_path_sum),
                    onDismiss = { editRishPath = false },
                    onSave = { value ->
                        rishPath = value.trim()
                        DataStore.rootRishPath = rishPath
                        editRishPath = false
                        probe(force = true, announce = true)
                    },
                )
            }
        },
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.root_section_title)) }
        item(key = "root-card") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "status") {
                        val current = availability
                        val summary = when {
                            checking -> stringResource(R.string.root_status_checking)
                            current?.kind == RootShell.Kind.ROOT ->
                                stringResource(R.string.root_status_root) + current.detail.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                            current?.kind == RootShell.Kind.RISH ->
                                stringResource(R.string.root_status_rish) + (current.rishPath?.let { " · $it" }.orEmpty())
                            // An unanswered su prompt is not "no root": say so instead of inviting a rollback.
                            current?.timedOut == true -> stringResource(R.string.root_status_probe_timeout)
                            else -> stringResource(R.string.root_status_none)
                        }
                        BasicComponent(
                            title = stringResource(R.string.root_status_title),
                            summary = if (current == null && !checking) stringResource(R.string.root_status_probe) else summary,
                            enabled = !checking,
                            onClick = { probe(force = true, announce = true) },
                        )
                    }
                    item(key = "rish-path") {
                        BasicComponent(
                            title = stringResource(R.string.root_rish_path_title),
                            summary = rishPath.ifBlank { stringResource(R.string.root_rish_path_sum) },
                            enabled = !checking,
                            onClick = { editRishPath = true },
                        )
                    }
                    item(key = "global-proxy") {
                        SwitchPreference(
                            checked = rootGlobalProxy,
                            title = stringResource(R.string.root_global_proxy_title),
                            summary = stringResource(R.string.root_global_proxy_sum),
                            onCheckedChange = { enabled ->
                                if (!enabled) {
                                    rootGlobalProxy = false
                                    DataStore.rootGlobalProxy = false
                                    if (!DataStore.serviceState.canStop) {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { RootProxyManager.restoreQuietly() }
                                        }
                                    }
                                    stopForRestart()
                                } else if (hasAccess(needRoot = false)) {
                                    val conflict = RootRuntime.globalProxyConflict()
                                    if (conflict != null) {
                                        showMessage(conflict)
                                    } else {
                                        rootGlobalProxy = true
                                        DataStore.rootGlobalProxy = true
                                        probe(force = false)
                                        stopForRestart()
                                    }
                                }
                            },
                        )
                    }
                    item(key = "auto-redirect") {
                        SwitchPreference(
                            checked = rootAutoRedirect,
                            title = stringResource(R.string.root_auto_redirect_title),
                            summary = stringResource(R.string.root_auto_redirect_sum),
                            onCheckedChange = { enabled ->
                                if (!enabled || hasAccess(needRoot = true)) {
                                    rootAutoRedirect = enabled
                                    DataStore.rootAutoRedirect = enabled
                                    if (enabled) {
                                        // TUN auto_redirect only exists in VPN service mode.
                                        DataStore.serviceMode = Key.MODE_VPN
                                        if (rootEbpf) {
                                            rootEbpf = false
                                            DataStore.rootEbpf = false
                                        }
                                    }
                                    stopForRestart()
                                }
                            },
                        )
                    }
                    item(key = "ebpf") {
                        SwitchPreference(
                            checked = rootEbpf,
                            title = stringResource(R.string.root_ebpf_title),
                            summary = stringResource(R.string.root_ebpf_sum),
                            onCheckedChange = { enabled ->
                                if (!enabled || hasAccess(needRoot = true)) {
                                    // The global proxy is device-wide and cannot honor the eBPF UID policy: the two
                                    // modes are mutually exclusive, so refuse here instead of starting both.
                                    val conflict = if (enabled && rootGlobalProxy) {
                                        context.getString(R.string.root_global_proxy_ebpf_conflict)
                                    } else {
                                        null
                                    }
                                    // eBPF needs the mixed inbound listening even when VPN mode had it disabled:
                                    // check its port does not collide with another active listener now.
                                    val pending = mapOf(SettingsRegistry.ROOT_EBPF.key to SettingsRegistry.ROOT_EBPF.encode(true))
                                    when {
                                        conflict != null -> showMessage(conflict)
                                        enabled && SettingsRegistry.portConflict(pending) != null ->
                                            showMessage(SettingChecks.portConflict(pending))
                                        else -> {
                                            rootEbpf = enabled
                                            DataStore.rootEbpf = enabled
                                            if (enabled && rootAutoRedirect) {
                                                rootAutoRedirect = false
                                                DataStore.rootAutoRedirect = false
                                            }
                                            stopForRestart()
                                        }
                                    }
                                }
                            },
                        )
                    }
                    item(key = "restore-proxy") {
                        BasicComponent(
                            title = stringResource(R.string.root_restore_proxy_title),
                            summary = stringResource(R.string.root_restore_proxy_sum),
                            onClick = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) { runCatching { RootProxyManager.restore() } }
                                    val text = when {
                                        result.isFailure -> result.exceptionOrNull()?.readableMessage ?: "restore failed"
                                        result.getOrNull()?.getOrNull() == true -> context.getString(R.string.root_restore_proxy_done)
                                        else -> context.getString(R.string.root_restore_proxy_none)
                                    }
                                    snackbar.showSnackbar(text)
                                }
                            },
                        )
                    }
                }
            }
        }
        item(key = "note") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "note-row") {
                        BasicComponent(summary = stringResource(R.string.root_note))
                    }
                }
            }
        }
        item(key = "tail") { Spacer(Modifier.height(24.dp)) }
    }
}
