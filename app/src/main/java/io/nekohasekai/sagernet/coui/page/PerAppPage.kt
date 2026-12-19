@file:OptIn(ExperimentalScrollBarApi::class)

package io.nekohasekai.sagernet.coui.page

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Copy
import io.github.suqi8.coui.kmp.icon.extended.Paste
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingsBehavior
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPageScaffold
import io.nekohasekai.sagernet.coui.ui.couiPageScroll
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.SettingTextDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.route.RouteRule
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.ui.PackageNameInput
import io.nekohasekai.sagernet.utils.PackageCache
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/** One installed app row of the per-app screen. */
private class PerAppEntry(
    val packageName: String,
    val label: String,
    val system: Boolean,
)

/** The per-app preferences read off the main thread when the page opens. */
private class PerAppPrefs(
    val selected: Set<String>,
    val individual: String,
    val bypass: Boolean,
    val proxyApps: Boolean,
)

private fun parseIndividual(raw: String): Set<String> =
    raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet())

/**
 * The browser packages installed on this device: every handler for web links plus the system's
 * default browser. The bundled preset can only know common packages, so this catches OEM browsers
 * (ColorOS/MIUI/OriginOS/HarmonyOS, etc.) that "auto select proxy apps" would otherwise leave out.
 */
private fun installedBrowserPackages(context: Context): Set<String> {
    val pm = context.packageManager
    val result = LinkedHashSet<String>()
    val browserIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
    runCatching {
        pm.resolveActivity(browserIntent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }.getOrNull()?.let(result::add)
    runCatching {
        pm.queryIntentActivities(browserIntent, PackageManager.MATCH_DEFAULT_ONLY)
    }.getOrNull()?.forEach { result.add(it.activityInfo.packageName) }
    // resolveActivity only reports the default handler, so query every handler for both web schemes
    // as well to cover browsers that are installed but not currently set as the default.
    for (url in listOf("https://example.com", "http://example.com")) {
        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        runCatching {
            pm.resolveActivity(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.getOrNull()?.let(result::add)
        runCatching {
            pm.queryIntentActivities(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()?.forEach { result.add(it.activityInfo.packageName) }
    }
    result.remove(BuildConfig.APPLICATION_ID)
    return result
}

/**
 * Application-scoped single writer for the per-app preferences. Writes from rapid toggles are queued in order
 * and survive page disposal (leaving the screen must not cancel an in-flight write).
 */
private object PerAppPrefsWriter {
    private class Task(val block: () -> Unit, val done: CompletableDeferred<Unit>? = null)

    private val tasks = Channel<Task>(Channel.UNLIMITED)
    private val main = Handler(Looper.getMainLooper())
    private val reload = Runnable { SettingsBehavior.reloadIfRunning() }

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (task in tasks) {
                val written = runCatching { task.block() }
                written.onFailure { Logs.w(it) }
                if (written.isSuccess) scheduleReload()
                task.done?.complete(Unit)
            }
        }
    }

    /** Coalesce rapid toggles into one service reload once the writes settle (500 ms). */
    private fun scheduleReload() {
        main.removeCallbacks(reload)
        main.postDelayed(reload, 500L)
    }

    fun submit(block: () -> Unit) {
        tasks.trySend(Task(block))
    }

    suspend fun writeAndWait(block: () -> Unit) {
        val done = CompletableDeferred<Unit>()
        tasks.trySend(Task(block, done))
        done.await()
    }
}

/**
 * Apps VPN mode in COUI: the allow/bypass mode switch, a searchable checkbox list of installed apps, and the
 * clipboard import/export plus auto-select actions. Writes the same [DataStore] keys the View screen used.
 */
@Composable
fun PerAppPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val pageScope = rememberCoroutineScope()
    var showSystem by rememberSaveable { mutableStateOf(true) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        val next = query.trim()
        if (next.isEmpty()) {
            appliedQuery = ""
            return@LaunchedEffect
        }
        delay(120)
        appliedQuery = next
    }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var individualText by remember { mutableStateOf("") }
    var bypass by remember { mutableStateOf(false) }
    var proxyApps by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var prefsLoaded by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<PerAppEntry>>(emptyList()) }
    var snapshot by remember { mutableStateOf<PackageCache.Snapshot?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var confirmDisable by rememberSaveable { mutableStateOf(false) }
    var addNames by rememberSaveable { mutableStateOf(false) }
    var autoSelect by rememberSaveable { mutableStateOf(false) }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val contentListState = rememberLazyListState()
    val resultsListState = rememberLazyListState()
    // Hide the IME when either list starts scrolling.
    LaunchedEffect(resultsListState) {
        snapshotFlow { resultsListState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) focusManager.clearFocus()
        }
    }
    LaunchedEffect(contentListState) {
        snapshotFlow { contentListState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) focusManager.clearFocus()
        }
    }

    LaunchedEffect(Unit) {
        val prefs = withContext(Dispatchers.IO) {
            runCatching {
                val individual = DataStore.individual
                PerAppPrefs(
                    selected = parseIndividual(individual),
                    individual = individual,
                    bypass = DataStore.bypass,
                    proxyApps = DataStore.proxyApps,
                )
            }.getOrNull()
        }
        if (prefs != null) {
            selected = prefs.selected
            individualText = prefs.individual
            bypass = prefs.bypass
            proxyApps = prefs.proxyApps
        }
        prefsLoaded = true
    }

    // Package listing is scanned on IO (PackageCache's loader blocks until the first snapshot). Refresh when the
    // page resumes so apps installed/uninstalled while away show up without touching the main thread.
    var refreshKey by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && loaded) refreshKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refreshKey) {
        val snap = withContext(Dispatchers.IO) {
            runCatching {
                if (loaded || refreshKey > 0) PackageCache.reload() else PackageCache.snapshot()
            }.getOrNull() ?: runCatching { PackageCache.snapshot() }.getOrNull()
        } ?: return@LaunchedEffect
        val entries = withContext(Dispatchers.IO) {
            snap.installedPackages.values
                .filter { it.packageName != BuildConfig.APPLICATION_ID }
                .mapNotNull { info ->
                    info.applicationInfo?.let { appInfo ->
                        PerAppEntry(
                            packageName = info.packageName,
                            label = snap.loadLabel(info.packageName),
                            system = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        )
                    }
                }
                .sortedBy { it.label.lowercase() }
        }
        snapshot = snap
        apps = entries
        loaded = true
    }

    // "Selected first" is fixed when the list / preferences become ready (and again when the list refreshes
    // or the system-app filter changes), never on `selected`: recomputing on every toggle would re-sort the
    // list while the user is looking at it and make the row they just tapped jump to the top. Only the
    // rows' `checked` state follows `selected` after that.
    val shownApps = remember(apps, showSystem, prefsLoaded) {
        val base = if (showSystem) apps else apps.filter { !it.system }
        base.sortedWith(
            compareByDescending<PerAppEntry> { it.packageName in selected }
                .thenBy { it.label.lowercase() }
                .thenBy { it.packageName.lowercase() }
        )
    }
    val visible by remember(shownApps) {
        derivedStateOf {
            if (appliedQuery.isBlank()) {
                shownApps
            } else {
                shownApps.filter { entry ->
                    entry.label.contains(appliedQuery, ignoreCase = true) ||
                        entry.packageName.contains(appliedQuery, ignoreCase = true)
                }
            }
        }
    }

    // Editing the list updates DataStore.individual only; enabling the mode is an explicit action (mode switch,
    // importing a non-empty selection, or checking an app). Clearing the list never turns proxyApps on.
    fun persistSelection(next: Set<String>, enableMode: Boolean = false) {
        val sorted = next.distinct().sorted().toSet()
        selected = sorted
        val text = sorted.joinToString("\n")
        individualText = text
        PerAppPrefsWriter.submit {
            DataStore.individual = text
            if (enableMode && sorted.isNotEmpty()) DataStore.proxyApps = true
        }
        if (enableMode && sorted.isNotEmpty()) proxyApps = true
    }

    fun saveBypass(value: Boolean) {
        bypass = value
        PerAppPrefsWriter.submit { DataStore.bypass = value }
    }

    fun togglePackage(packageName: String, checked: Boolean) {
        val next = selected.toMutableSet()
        if (checked) next += packageName else next -= packageName
        persistSelection(next, enableMode = checked)
    }

    CouiPageScaffold(
        title = stringResource(R.string.proxied_apps),
        modifier = modifier,
        onBack = {
            focusManager.clearFocus()
            onBack()
        },
        wide = isWideWindow(),
        topBarSearchState = searchState,
        actions = {
            // Clipboard import / export as the same circular icon buttons the editors' top bars use.
            CouiCircleAction(
                icon = COUIIcons.Paste,
                contentDescription = stringResource(R.string.action_import),
                onClick = {
                    focusManager.clearFocus()
                    val text = SagerNet.getClipboardText()
                    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                    if (lines.isEmpty()) return@CouiCircleAction
                    val mode = lines.first().toBooleanStrictOrNull()
                    val names = (if (mode == null) lines else lines.drop(1))
                        .filter { it != RouteRule.UNKNOWN_PACKAGE && PackageNameInput.isPackageName(it) }
                    if (mode != null) saveBypass(mode)
                    persistSelection(names.toSet(), enableMode = true)
                },
            )
            CouiCircleAction(
                icon = COUIIcons.Copy,
                contentDescription = stringResource(R.string.action_export_clipboard),
                onClick = {
                    focusManager.clearFocus()
                    SagerNet.trySetPrimaryClip("$bypass\n$individualText")
                },
            )
        },
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = {
                    searching = it
                    if (!it) {
                        query = ""
                        focusManager.clearFocus()
                    }
                },
                cancelText = stringResource(android.R.string.cancel),
                label = stringResource(R.string.search_apps),
            )
        },
        overlays = {
            if (confirmDisable) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.proxied_apps),
                    summary = stringResource(R.string.confirm_disable_proxied_apps),
                    confirmText = stringResource(R.string.disable),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        confirmDisable = false
                        proxyApps = false
                        pageScope.launch {
                            PerAppPrefsWriter.writeAndWait { DataStore.proxyApps = false }
                            onBack()
                        }
                    },
                    onDismiss = { confirmDisable = false },
                )
            }
            if (confirmClear) {
                CouiConfirmDialog(
                    show = true, title = stringResource(R.string.delete),
                    summary = stringResource(R.string.confirm_clear),
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    // Clear only the package list; leave the enable-mode switch as the user set it.
                    onConfirm = { persistSelection(emptySet()); confirmClear = false },
                    onDismiss = { confirmClear = false },
                )
            }
            if (addNames) {
                SettingTextDialog(
                    row = SettingRow(
                        key = null, kind = SettingRow.Kind.TEXT,
                        title = stringResource(R.string.picker_add_package),
                        summary = stringResource(R.string.picker_add_package),
                    ),
                    onDismiss = { addNames = false },
                    onSave = { text ->
                        val names = text.split(Regex("[\\s,]+")).filter { PackageNameInput.isPackageName(it) }
                        persistSelection(selected + names, enableMode = true)
                        addNames = false
                    },
                )
            }
            if (autoSelect) {
                CouiConfirmDialog(
                    show = true, title = stringResource(R.string.auto_select_proxy_apps),
                    summary = stringResource(R.string.auto_select_proxy_apps_message),
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = {
                        val bypassMode = bypass
                        val installed = snapshot?.installedPackages?.keys
                            ?.filter { it != BuildConfig.APPLICATION_ID }?.toSet().orEmpty()
                        autoSelect = false
                        pageScope.launch {
                            // Asset + PackageManager reads are IO work; keep the main thread free.
                            val preset = withContext(Dispatchers.IO) {
                                val fromAsset = runCatching {
                                    context.assets.open("proxy_packagename.txt").bufferedReader().useLines { lines ->
                                        lines.map { it.trim() }.filter { it.isNotEmpty() && PackageNameInput.isPackageName(it) }.toSet()
                                    }
                                }.getOrDefault(emptySet())
                                fromAsset + installedBrowserPackages(context)
                            }
                            // Preset lists apps that need proxying; in bypass mode select everything else.
                            persistSelection(if (bypassMode) installed - preset + "android" else preset, enableMode = true)
                        }
                    },
                    onDismiss = { autoSelect = false },
                )
            }
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                LazyColumn(
                    state = contentListState,
                    modifier = Modifier.couiPageScroll(scope).topAppBarSearchContent(searchState),
                    contentPadding = scope.contentPadding,
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    item(key = "mode") {
                        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                            CardListGroup {
                                item(key = "enabled") {
                                    SwitchPreference(
                                        checked = proxyApps,
                                        onCheckedChange = { enabled ->
                                            if (enabled) {
                                                proxyApps = true
                                                PerAppPrefsWriter.submit { DataStore.proxyApps = true }
                                            } else {
                                                // Turning the mode off is confirmed instead of silently leaving the page.
                                                confirmDisable = true
                                            }
                                        },
                                        title = stringResource(R.string.proxied_apps),
                                        summary = stringResource(
                                            if (bypass) R.string.bypass_apps_summary else R.string.proxied_apps_summary
                                        ),
                                    )
                                }
                                item(key = "bypass") {
                                    SwitchPreference(
                                        checked = bypass,
                                        onCheckedChange = { saveBypass(it) },
                                        title = stringResource(R.string.bypass_apps),
                                        summary = stringResource(
                                            if (bypass) R.string.bypass_apps_summary else R.string.proxied_apps_summary
                                        ),
                                        enabled = proxyApps,
                                    )
                                }
                            }
                        }
                    }
                    item(key = "cat-actions") { PreferenceCategory(title = stringResource(R.string.menu_tools)) }
                    item(key = "actions") {
                        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                            CardListGroup {
                                item(key = "show-system") {
                                    SwitchPreference(
                                        checked = showSystem, onCheckedChange = { showSystem = it },
                                        title = stringResource(R.string.show_system_apps),
                                    )
                                }
                                item(key = "add") {
                                    BasicComponent(
                                        title = stringResource(R.string.picker_add_package),
                                        onClick = {
                                            focusManager.clearFocus()
                                            addNames = true
                                        },
                                    )
                                }
                                item(key = "auto") {
                                    BasicComponent(
                                        title = stringResource(R.string.auto_select_proxy_apps),
                                        onClick = {
                                            focusManager.clearFocus()
                                            autoSelect = true
                                        },
                                    )
                                }
                                item(key = "clear") {
                                    BasicComponent(
                                        title = stringResource(R.string.delete),
                                        onClick = {
                                            focusManager.clearFocus()
                                            confirmClear = true
                                        },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "cat-apps") {
                        PreferenceCategory(title = stringResource(R.string.apps, shownApps.size))
                    }
                    if (!loaded) {
                        item(key = "apps-loading") {
                            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                                CardListGroup {
                                    item(key = "apps-loading-row") {
                                        BasicComponent(title = stringResource(R.string.coui_loading))
                                    }
                                }
                            }
                        }
                    } else {
                        items(shownApps, key = { it.packageName }) { entry ->
                            PerAppAppCard(
                                entry = entry,
                                checked = entry.packageName in selected,
                                onCheckedChange = { checked ->
                                    focusManager.clearFocus()
                                    togglePackage(entry.packageName, checked)
                                },
                            )
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(32.dp)) }
                }
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(contentListState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    trackPadding = scope.contentPadding,
                )
            }
            if (searchState.isResultsVisible) {
                LazyColumn(
                    state = resultsListState,
                    modifier = Modifier.couiPageScroll(scope).topAppBarSearchResults(searchState),
                    contentPadding = scope.contentPadding,
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (!loaded) {
                        item(key = "apps-loading") {
                            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                                CardListGroup {
                                    item(key = "apps-loading-row") {
                                        BasicComponent(title = stringResource(R.string.coui_loading))
                                    }
                                }
                            }
                        }
                    } else if (visible.isEmpty() && query.isNotBlank()) {
                        item(key = "no-results") { EmptyState(title = stringResource(R.string.coui_no_results)) }
                    } else {
                        item(key = "cat-apps") {
                            PreferenceCategory(title = stringResource(R.string.apps, visible.size))
                        }
                        items(visible, key = { it.packageName }) { entry ->
                            PerAppAppCard(
                                entry = entry,
                                checked = entry.packageName in selected,
                                onCheckedChange = { checked ->
                                    focusManager.clearFocus()
                                    togglePackage(entry.packageName, checked)
                                },
                            )
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(32.dp)) }
                }
                VerticalScrollBar(
                    adapter = rememberScrollBarAdapter(resultsListState),
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    trackPadding = scope.contentPadding,
                )
            }
        }
    }
}

@Composable
private fun PerAppAppCard(
    entry: PerAppEntry,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        CardListGroup {
            item(key = "app-${entry.packageName}") {
                CheckboxPreference(
                    title = entry.label,
                    summary = if (entry.system) entry.packageName else null,
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    }
}
