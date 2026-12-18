package io.nekohasekai.sagernet.coui.page

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.Manifest
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.preference.PreferenceDataStore
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.expandableGroup
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.ExpandLess
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.Stopwatch
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.ListPreferenceEntry
import io.github.suqi8.coui.kmp.preference.MultiSelectListPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingsXml
import io.nekohasekai.sagernet.coui.state.StoreValues
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiOverlayDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.CouiTextInputDialog
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.RuleSetPickerDialog
import io.nekohasekai.sagernet.coui.ui.StoreSettingRow
import io.nekohasekai.sagernet.coui.ui.UnsavedChangesDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.RouteDnsSettings
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.group.RemoteRouteUpdater
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.matsuri.proxy.PreferenceBindingManager
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.outbound.config.DnsServers
import io.nekohasekai.sagernet.route.OutboundIds
import io.nekohasekai.sagernet.route.RouteDns
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.route.RouteRule
import io.nekohasekai.sagernet.route.RuleEnv
import io.nekohasekai.sagernet.route.RuleIssue
import io.nekohasekai.sagernet.route.RuleSetCatalog
import io.nekohasekai.sagernet.route.RuleType
import io.nekohasekai.sagernet.ui.route.RouteQuickSwitch
import io.nekohasekai.sagernet.ui.route.RouteRuleChecks
import io.nekohasekai.sagernet.ui.route.RouteServers
import io.nekohasekai.sagernet.ui.route.RouteTexts
import io.nekohasekai.sagernet.ui.route.RuleSetLabels
import io.nekohasekai.sagernet.utils.PackageCache
import io.nekohasekai.sagernet.utils.WifiStateAccess
import io.nekohasekai.sagernet.validation.Empty
import io.nekohasekai.sagernet.validation.Severity
import io.nekohasekai.sagernet.validation.Validation
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The TLS-fragment menu key: bit 1 handshake, bit 2 records, like the View editor's `tls_fragment` menu. */
private const val FRAGMENT_KEY = "tls_fragment"
private const val FRAGMENT_HANDSHAKE = 1
private const val FRAGMENT_RECORDS = 2
private const val FRAGMENT_BOTH = 3

private val RULE_TEXT_KEYS = listOf(
    "name", "action", "outbound_id", "reject_method", "strategy", "network", "protocol", "ip_version",
    "override_address", "override_port", "tls_fragment_fallback_delay",
)

private val RULE_LIST_KEYS = listOf(
    "domain_suffix", "domain", "ip_cidr", "rule_set", "package_name", "network_type", "domain_keyword",
    "domain_regex", "source_ip_cidr", "port", "port_range", "source_port", "source_port_range", "inbound",
    "package_name_regex", "process_name", "process_path", "process_path_regex", "wifi_ssid", "wifi_bssid",
)

private val RULE_BOOL_KEYS = listOf(
    "sniff_override_dest", "ip_is_private", "source_ip_is_private", "invert", "no_drop", "network_is_expensive",
)

/** The members inside the rule editor's collapsed Advanced group. */
private val ADVANCED_KEYS = listOf(
    "domain_keyword", "domain_regex", "ip_is_private", "source_ip_cidr", "source_ip_is_private", "port",
    "port_range", "source_port", "source_port_range", "network", "protocol", "ip_version", "inbound", "invert",
    "override_address", "override_port", FRAGMENT_KEY, "tls_fragment_fallback_delay", "no_drop",
    "package_name_regex", "process_name", "process_path", "process_path_regex", "network_is_expensive",
    "wifi_ssid", "wifi_bssid",
)

/** The regex fields keep commas as text; every other list splits on commas and whitespace too. */
private val REGEX_KEYS = setOf("domain_regex", "package_name_regex", "process_path_regex")

/** Values taken line by line (RouteValues: regexes, process paths, Wi-Fi names and a pasted rule-set list). */
private val LINE_KEYS = REGEX_KEYS + setOf("process_path", "wifi_ssid", "rule_set")

/** Android names apps by package: these desktop fields show only when a desktop rule brought a value. */
private val DESKTOP_ONLY_KEYS = listOf("process_name", "process_path", "process_path_regex")

/** Simple-menu rows of `route_rule_preferences.xml` rendered as COUI dropdown rows. */
private val RULE_MENU_KEYS = setOf(
    "action", "outbound_id", "reject_method", "strategy", "network", "protocol", "ip_version", FRAGMENT_KEY,
)

/**
 * The in-memory edit state between the route profile list, its rule editor and the app picker, mirroring the View
 * editor's "edits stay in memory until Apply". Keyed by route id (0 for a new profile). Rule sessions keep the
 * store bound to a rule while the rule editor is off screen (the app picker is a navigation entry of its own).
 */
object RouteDrafts {

    class RuleSession(val rule: RouteRule) {
        var initialized = false
        var dirty = false

        /** RouteRuleEditor Stash::fragmentDelay, kept across the sub-pages of one rule edit. */
        var fragmentDelay = ""
    }

    class Draft(var profile: RouteProfile) {
        var loaded = false
        var dirty = false
        var servers: List<Pair<Long, String>> = emptyList()
        var appLabels: Map<String, String> = emptyMap()
        var catalog: RuleSetCatalog? = null
        private val sessions = HashMap<Int, RuleSession>()

        fun session(index: Int, fresh: () -> RuleSession): RuleSession = sessions.getOrPut(index, fresh)

        fun clearSession(index: Int) {
            sessions.remove(index)
        }
    }

    private val drafts = HashMap<Long, Draft>()
    private val _revision = MutableStateFlow(0L)

    /** Bumped when a rule editor writes back, so a still-composed list re-reads its draft. */
    val revision: StateFlow<Long> = _revision

    @Synchronized
    fun get(key: Long): Draft? = drafts[key]

    @Synchronized
    fun put(key: Long, draft: Draft) {
        drafts[key] = draft
    }

    @Synchronized
    fun remove(key: Long) {
        drafts.remove(key)
    }

    fun bump() {
        _revision.value = _revision.value + 1
    }

    /** "Rule N", the smallest N no rule is named after. */
    fun nextRuleName(context: Context, rules: List<RouteRule>): String {
        val taken = rules.mapTo(HashSet()) { it.name }
        var n = 1
        while (context.getString(R.string.route_rule_default_name, n) in taken) n++
        return context.getString(R.string.route_rule_default_name, n)
    }
}

private class LoadedDraft(
    val profile: RouteProfile,
    val servers: List<Pair<Long, String>>,
    val appLabels: Map<String, String>,
    val catalog: RuleSetCatalog,
)

/** The route DNS text field being edited. */
private enum class RouteDnsField { Remote, Direct }

private fun loadRouteDraft(context: Context, routeId: Long): LoadedDraft? {
    val profile = if (routeId > 0L) RouteManager.get(routeId) else RouteProfile()
    profile ?: return null
    nameRules(context, profile)
    val packages = profile.rules.flatMap { rule ->
        rule.package_name.filter { it != RouteRule.UNKNOWN_PACKAGE }
    }.distinct()
    val labels = if (packages.isEmpty()) emptyMap() else {
        val cache = PackageCache.snapshot()
        packages.associateWith { cache.loadLabel(it) }
    }
    return LoadedDraft(
        profile,
        RouteServers.list(),
        labels,
        RouteManager.catalog(),
    )
}

/** routeItemNameRules: unnamed custom rules become "Rule N", a repeated name gets " (2)", " (3)". */
private fun nameRules(context: Context, profile: RouteProfile) {
    val custom = RuleType.CUSTOM.id
    val taken = profile.rules.filter { it.type != custom }.mapTo(HashSet()) { it.name }
    var next = 1
    for (rule in profile.rules) {
        if (rule.type != custom) continue
        if (rule.name.isBlank()) {
            while (context.getString(R.string.route_rule_default_name, next) in taken) next++
            rule.name = context.getString(R.string.route_rule_default_name, next)
        } else {
            val base = rule.name
            var n = 2
            while (rule.name in taken) rule.name = "$base (${n++})"
        }
        taken.add(rule.name)
    }
}

private fun outboundLabel(context: Context, id: Long, servers: Map<Long, String>): String = when (id) {
    OutboundIds.PROXY, OutboundIds.DIRECT, OutboundIds.BLOCK -> OutboundIds.toName(id)
    OutboundIds.WARP_BYPASS -> context.getString(R.string.route_outbound_no_exit)
    OutboundIds.HIJACK_DNS -> "hijack-dns"
    else -> servers[id] ?: RouteServers.label(id)
        ?: context.getString(R.string.route_rule_missing_server, id)
}

private fun splitValues(text: String?): List<String> =
    text.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }

private fun summarize(values: List<String>, max: Int): String {
    if (values.isEmpty()) return ""
    val shown = values.take(max).joinToString(", ")
    return if (values.size > max) "$shown…" else shown
}

private fun packageSummary(context: Context, values: List<String>): String {
    if (values.isEmpty()) return ""
    if (values.size > 5) return context.getString(R.string.apps_message, values.size)
    return values.joinToString(", ") {
        if (it == RouteRule.UNKNOWN_PACKAGE) context.getString(R.string.route_rule_unknown_apps)
        else PackageCache.loadLabel(it)
    }
}

private fun normalizeListValue(key: String, text: String): String {
    if (key !in RULE_LIST_KEYS) return text.trim()
    val parts = when {
        key in LINE_KEYS -> text.split('\n')
        key == "process_name" -> text.split(Regex("[,;\\t]+"))
        else -> text.split(Regex("[,;\\s]+"))
    }
    return parts.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
}

private fun fragmentLabel(context: Context, mode: Int): String {
    val labels = context.resources.getStringArray(R.array.route_rule_tls_fragment_entries)
    return labels.getOrNull(mode) ?: labels.firstOrNull().orEmpty()
}

private fun networkTypeSummary(context: Context, values: List<String>): String {
    val labels = context.resources.getStringArray(R.array.route_rule_network_type_entries)
    val names = values.map { labels.getOrNull(RouteRule.NETWORK_TYPES.indexOf(it)) ?: it }
    return if (names.isEmpty()) "" else names.joinToString(", ")
}

private fun menuOptions(
    context: Context,
    key: String,
    row: SettingRow?,
    store: PreferenceDataStore,
    servers: Map<Long, String>,
): Pair<List<String>, List<String>> {
    when (key) {
        "action" -> {
            val current = StoreValues.text(store, "action", "route")
            val values = context.resources.getStringArray(R.array.route_rule_action_values).toList()
                .filter { (it != "hijack-dns" && it != "sniff") || it == current }
                .toMutableList()
            if (current !in values) values.add(current)
            return values.toList() to values.toList()
        }
        "outbound_id" -> {
            val current = StoreValues.text(store, "outbound_id").toLongOrNull() ?: OutboundIds.DIRECT
            val labels = ArrayList<String>()
            val ids = ArrayList<String>()
            fun add(label: String, id: Long) {
                labels.add(label)
                ids.add(id.toString())
            }
            add(OutboundIds.toName(OutboundIds.PROXY), OutboundIds.PROXY)
            add(OutboundIds.toName(OutboundIds.DIRECT), OutboundIds.DIRECT)
            add(OutboundIds.toName(OutboundIds.BLOCK), OutboundIds.BLOCK)
            add(context.getString(R.string.route_outbound_no_exit), OutboundIds.WARP_BYPASS)
            if (current == OutboundIds.HIJACK_DNS) add("hijack-dns", OutboundIds.HIJACK_DNS)
            for ((id, label) in servers) add(label, id)
            if (current > 0 && servers.keys.none { it == current }) {
                add(
                    RouteServers.label(current)
                        ?: context.getString(R.string.route_rule_missing_server, current),
                    current,
                )
            }
            return labels to ids
        }
        FRAGMENT_KEY -> {
            val current = StoreValues.text(store, FRAGMENT_KEY, "0").toIntOrNull() ?: 0
            val action = StoreValues.text(store, "action", "route")
            val outbound = StoreValues.text(store, "outbound_id").toLongOrNull() ?: OutboundIds.DIRECT
            val effective = if (action != "route") action else when (outbound) {
                OutboundIds.BLOCK -> "reject"
                OutboundIds.HIJACK_DNS -> "hijack-dns"
                else -> action
            }
            val count = if (current == FRAGMENT_BOTH || effective != "route-options") 4 else 3
            val labels = context.resources.getStringArray(R.array.route_rule_tls_fragment_entries)
                .take(count)
            return labels.toList() to (0 until count).map { it.toString() }
        }
    }
    val values = row?.let { r -> r.entryValues.ifEmpty { r.entries } } ?: emptyList()
    val entries = row?.let { r -> r.entries.ifEmpty { r.entryValues } } ?: emptyList()
    val current = StoreValues.text(store, key, row?.defaultValue)
    if (values.isNotEmpty() && current !in values) {
        return (entries + current) to (values + current)
    }
    return entries to values
}

/**
 * A route profile (the View editor's RouteProfileActivity): name, default outbound, quick switch and the ordered
 * rule list. Rules stay in [RouteDrafts] until Apply; the rule itself is edited by [RouteRuleEditPage].
 */
@Composable
fun RouteEditPage(
    routeId: Long,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onEditRule: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onRouteTester: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val disposed = remember { AtomicBoolean(false) }
    val draftRevision by RouteDrafts.revision.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var profile by remember { mutableStateOf<RouteProfile?>(null) }
    var servers by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var catalog by remember { mutableStateOf<RuleSetCatalog?>(null) }
    var appLabels by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var dirty by remember { mutableStateOf(false) }
    var nameEdit by rememberSaveable { mutableStateOf(false) }
    var quickPick by rememberSaveable { mutableStateOf(false) }
    var quickChoices by remember { mutableStateOf<List<RouteProfile>>(emptyList()) }
    var deleteIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var ruleIssues by remember { mutableStateOf<Map<Int, List<RuleIssue>>>(emptyMap()) }
    var currentName by remember { mutableStateOf<String?>(null) }
    var globalDns by remember { mutableStateOf<RouteDns?>(null) }
    var dnsFieldEdit by remember { mutableStateOf<RouteDnsField?>(null) }
    var remoteUrlEdit by rememberSaveable { mutableStateOf(false) }
    var confirmFetch by rememberSaveable { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { disposed.set(true) } }

    LaunchedEffect(routeId) {
        val existing = RouteDrafts.get(routeId)
        if (existing != null && existing.loaded && existing.dirty) {
            profile = existing.profile
            servers = existing.servers.toMap()
            catalog = existing.catalog
            appLabels = existing.appLabels
            dirty = true
            loaded = true
            revision++
            return@LaunchedEffect
        }
        try {
            val data = withContext(Dispatchers.IO) { loadRouteDraft(context, routeId) }
            if (disposed.get()) return@LaunchedEffect
            if (data == null) {
                onBack()
                return@LaunchedEffect
            }
            val draft = RouteDrafts.Draft(data.profile).apply {
                this.servers = data.servers
                this.appLabels = data.appLabels
                this.catalog = data.catalog
                loaded = true
            }
            RouteDrafts.put(routeId, draft)
            profile = data.profile
            servers = data.servers.toMap()
            catalog = data.catalog
            appLabels = data.appLabels
            dirty = false
            loaded = true
            revision++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) errorText = e.message ?: e.toString()
        }
    }

    fun changed() {
        dirty = true
        RouteDrafts.get(routeId)?.let { it.dirty = true }
        revision++
    }

    fun closeNow() {
        if (saving) return
        RouteDrafts.remove(routeId)
        onBack()
    }

    fun applyProfile() {
        val p = profile ?: return
        if (saving || disposed.get()) return
        saving = true
        // RouteProfile.copy() deep-copies every rule; validate and save that snapshot so edits made while
        // the IO pass is running cannot race with the loop or bypass validation.
        val snapshot = p.copy()
        if (snapshot.is_remote) snapshot.remote_url = snapshot.remote_url.trim()
        if (snapshot.custom_dns && snapshot.dns == null) snapshot.dns = RouteDns()
        snapshot.dns = snapshot.dns?.let {
            it.copy(
                remoteDns = DnsServers.normalizeDnsAddressList(it.remoteDns),
                directDns = DnsServers.normalizeDnsAddressList(it.directDns),
            )
        }
        scope.launch {
            try {
                val errors = withContext(Dispatchers.IO) {
                    val found = ArrayList<String>()
                    val nameProblem = Validation.required(snapshot.name)
                    if (nameProblem.isNotEmpty()) found.add("${context.getString(R.string.route_profile_name)}: $nameProblem")
                    if (snapshot.is_remote) {
                        val urlProblem = Validation.url(snapshot.remote_url, listOf("http", "https"), Empty.Required)
                        if (urlProblem.isNotEmpty()) {
                            found.add("${context.getString(R.string.route_profile_url)}: $urlProblem")
                        }
                    }
                    if (snapshot.custom_dns) {
                        val dnsProblem = (snapshot.dns ?: RouteDns()).problem()
                        if (dnsProblem.isNotEmpty()) found.add(dnsProblem)
                    }
                    val env = RuleEnv(catalog, RuleEnv.storedProfiles())
                    for (rule in snapshot.rules) {
                        if (rule.type == RuleType.ENDPOINT_PREFERRED_BY.id) continue
                        // A validation exception must fail the save, not fall through as "no issues".
                        val issues = rule.editorIssues(env)
                        for (issue in issues.filter { it.severity == Severity.Error }) {
                            val label = context.getString(
                                R.string.validation_route_rule_attr, rule.name, RouteRuleChecks.label(context, issue.attr),
                            )
                            found.add("$label: ${issue.message}")
                        }
                    }
                    found
                }
                if (disposed.get()) {
                    saving = false
                    return@launch
                }
                if (errors.isNotEmpty()) {
                    errorText = errors.joinToString("\n")
                    saving = false
                    return@launch
                }
                snapshot.name = snapshot.name.trim()
                val custom = RuleType.CUSTOM.id
                val kept = snapshot.rules.filterNot { it.isEmpty() && !(it.disabled && it.type == custom) }
                val toSave = snapshot.copy().apply { rules = kept.toMutableList() }
                withContext(Dispatchers.IO) { RouteManager.save(toSave) }
                // The save is committed: clean the draft even if this page was already popped, but never pop twice.
                RouteDrafts.remove(routeId)
                RouteDrafts.bump()
                if (!disposed.get()) {
                    dirty = false
                    saving = false
                    onSaved()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) {
                    errorText = e.message ?: e.toString()
                    saving = false
                }
            }
        }
    }

    fun openQuickPick() {
        if (saving || disposed.get()) return
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { RouteManager.usable() }
                if (disposed.get()) return@launch
                quickChoices = list
                quickPick = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) errorText = e.message ?: e.toString()
            }
        }
    }

    fun currentDns(): RouteDns = profile?.dns ?: globalDns ?: RouteDns()

    fun updateDns(change: (RouteDns) -> RouteDns) {
        val p = profile ?: return
        p.dns = change(p.dns ?: globalDns ?: RouteDns())
        changed()
    }

    fun doFetchRemote() {
        val p = profile ?: return
        if (saving || fetching || disposed.get()) return
        fetching = true
        val copy = p.copy()
        scope.launch {
            try {
                val warnings = ArrayList<String>()
                val error = withContext(Dispatchers.IO) { RemoteRouteUpdater.fetchInto(copy, warnings) }
                if (disposed.get()) {
                    fetching = false
                    return@launch
                }
                if (error != null) {
                    fetching = false
                    errorText = context.getString(R.string.route_profile_fetch_failed, error)
                    return@launch
                }
                val packages = copy.rules.flatMap { rule ->
                    rule.package_name.filter { it != RouteRule.UNKNOWN_PACKAGE }
                }.distinct()
                val resolved = withContext(Dispatchers.IO) {
                    val labels = if (packages.isEmpty()) emptyMap() else {
                        val cache = PackageCache.snapshot()
                        packages.associateWith { cache.loadLabel(it) }
                    }
                    RouteServers.list() to labels
                }
                p.rules = copy.rules
                p.default_outbound_id = copy.default_outbound_id
                p.remote_last_update = copy.remote_last_update
                if (p.name.isBlank()) p.name = copy.name
                servers = resolved.first.toMap()
                appLabels = resolved.second
                fetching = false
                changed()
                val loaded = context.getString(R.string.route_profile_fetched, p.rules.count { it.remote })
                snackbar.showSnackbar(
                    if (warnings.isEmpty()) {
                        context.getString(R.string.route_profile_fetched_title) + "\n" + loaded
                    } else {
                        context.getString(R.string.route_profile_fetched_warnings_title) + "\n" + loaded +
                            "\n\n" + warnings.joinToString("\n")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) {
                    fetching = false
                    errorText = e.message ?: e.toString()
                }
            }
        }
    }

    fun fetchRemote() {
        val p = profile ?: return
        if (saving || fetching || disposed.get()) return
        val problem = Validation.url(p.remote_url.trim(), listOf("http", "https"), Empty.Required)
        if (problem.isNotEmpty()) {
            errorText = context.getString(R.string.route_profile_invalid_url)
            return
        }
        if (p.rules.any { it.remote }) confirmFetch = true else doFetchRemote()
    }

    BackHandler(enabled = loaded) {
        if (!saving) {
            if (dirty) confirmClose = true else closeNow()
        }
    }

    val rules = profile?.rules.orEmpty()
    // Stable keys for the rule cards: reordering moves the same rule objects, so keying by list index would
    // attach a rule's composition state to its old slot. Identity + type/name keeps duplicates distinct.
    val ruleKeys = remember(rules, revision, draftRevision) {
        val seen = HashMap<String, Int>()
        rules.map { rule ->
            val base = "${rule.type}:${rule.name}:${System.identityHashCode(rule)}"
            val n = seen.getOrDefault(base, 0)
            seen[base] = n + 1
            if (n == 0) "rule-$base" else "rule-$base-$n"
        }
    }
    LaunchedEffect(draftRevision, revision, quickPick) {
        currentName = withContext(Dispatchers.IO) {
            runCatching { RouteManager.usable().firstOrNull { it.id == DataStore.currentRouteId }?.name }.getOrNull()
        }
    }
    LaunchedEffect(Unit) {
        globalDns = withContext(Dispatchers.IO) { runCatching { RouteDnsSettings.global() }.getOrNull() }
    }
    LaunchedEffect(profile, catalog, revision, draftRevision) {
        val p = profile ?: return@LaunchedEffect
        val snapshot = p.copy()
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val e = catalog?.let { RuleEnv(it, RuleEnv.storedProfiles()) }
                val issues = HashMap<Int, List<RuleIssue>>()
                if (e != null) {
                    snapshot.rules.forEachIndexed { index, rule ->
                        if (rule.type == RuleType.ENDPOINT_PREFERRED_BY.id) return@forEachIndexed
                        issues[index] = runCatching { rule.editorIssues(e) }.getOrDefault(emptyList())
                    }
                }
                e to issues
            }.getOrNull()
        }
        if (loaded != null) {
            ruleIssues = loaded.second
        }
    }

    CouiPage(
        title = stringResource(R.string.route_profile_title),
        modifier = modifier,
        subtitle = profile?.name.orEmpty(),
        onBack = { if (!saving) { if (dirty) confirmClose = true else closeNow() } },
        wide = isWideWindow(),
        snackbarHostState = snackbar,
        actions = {
            if (profile != null && profile?.is_raw != true) {
                CouiCircleAction(
                    icon = COUIIcons.Stopwatch,
                    contentDescription = stringResource(R.string.route_tester),
                    enabled = loaded && !saving,
                    onClick = onRouteTester,
                )
                CouiCircleAction(
                    icon = COUIIcons.Ok,
                    contentDescription = stringResource(R.string.apply),
                    enabled = loaded && !saving,
                    container = true,
                    onClick = { applyProfile() },
                )
            }
        },
        overlays = {
            if (nameEdit) {
                val p = profile
                if (p != null) {
                    CouiTextInputDialog(
                        title = stringResource(R.string.route_profile_name),
                        initial = p.name,
                        onDismiss = { nameEdit = false },
                        onSave = { p.name = it; changed() },
                    )
                }
            }
            if (quickPick) {
                val list = quickChoices
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.route_profile_quick_switch),
                    items = list.map { it.name.ifBlank { "#${it.id}" } },
                    onPick = { i ->
                        quickPick = false
                        val picked = list.getOrNull(i)
                        if (picked != null && picked.id != DataStore.currentRouteId) {
                            scope.launch {
                                try {
                                    val kept = RouteQuickSwitch.switchTo(picked.id)
                                    val message = context.getString(
                                        R.string.route_switched, picked.name.ifBlank { "#${picked.id}" },
                                    ) + if (kept != null) "\n" + context.getString(R.string.route_group_keeps_own, kept) else ""
                                    snackbar.showSnackbar(message)
                                    if (!disposed.get()) revision++
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    if (!disposed.get()) errorText = e.message ?: e.toString()
                                }
                            }
                        }
                    },
                    onDismiss = { quickPick = false },
                )
            }
            val target = deleteIndex
            if (target != null) {
                val rule = profile?.rules?.getOrNull(target)
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.delete),
                    summary = rule?.name,
                    confirmText = stringResource(R.string.delete),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        if (!saving) {
                            profile?.rules?.let { list ->
                                if (target in list.indices) {
                                    list.removeAt(target)
                                    changed()
                                }
                            }
                            deleteIndex = null
                        }
                    },
                    onDismiss = { deleteIndex = null },
                )
            }
            if (confirmClose) {
                UnsavedChangesDialog(
                    onSave = {
                        if (!saving) {
                            confirmClose = false
                            applyProfile()
                        }
                    },
                    onDiscard = {
                        if (!saving) {
                            confirmClose = false
                            closeNow()
                        }
                    },
                    onCancel = { if (!saving) confirmClose = false },
                )
            }
            if (remoteUrlEdit) {
                val p = profile
                if (p != null) {
                    CouiTextInputDialog(
                        title = stringResource(R.string.route_profile_url),
                        initial = p.remote_url,
                        summary = stringResource(R.string.route_profile_url_hint),
                        onDismiss = { remoteUrlEdit = false },
                        onSave = { p.remote_url = it.trim(); changed() },
                    )
                }
            }
            val dnsField = dnsFieldEdit
            if (dnsField != null) {
                val dns = currentDns()
                CouiTextInputDialog(
                    title = stringResource(
                        if (dnsField == RouteDnsField.Remote) R.string.remote_dns else R.string.direct_dns,
                    ),
                    initial = if (dnsField == RouteDnsField.Remote) dns.remoteDns else dns.directDns,
                    summary = stringResource(R.string.dns_address_dialog_message),
                    multiline = true,
                    onDismiss = { dnsFieldEdit = null },
                    onSave = { text ->
                        updateDns { d ->
                            if (dnsField == RouteDnsField.Remote) d.copy(remoteDns = text) else d.copy(directDns = text)
                        }
                        dnsFieldEdit = null
                    },
                )
            }
            if (confirmFetch) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.route_profile_fetch),
                    summary = stringResource(R.string.route_profile_fetch_confirm),
                    confirmText = stringResource(R.string.route_profile_fetch),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = {
                        confirmFetch = false
                        doFetchRemote()
                    },
                    onDismiss = { confirmFetch = false },
                )
            }
            val message = errorText
            if (message != null) {
                CouiMessageDialog(
                    title = stringResource(R.string.route_rule_invalid_title),
                    message = message,
                    onDismiss = { errorText = null },
                )
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
        } else {
            item(key = "cat-profile") { PreferenceCategory(title = stringResource(R.string.route_profile_title)) }
            item(key = "profile-card") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "name") {
                            BasicComponent(
                                title = stringResource(R.string.route_profile_name),
                                summary = profile?.name?.ifBlank { stringResource(R.string.route_profile_name) },
                                enabled = profile?.is_raw != true && !saving,
                                onClick = { nameEdit = true },
                            )
                        }
                        item(key = "default-outbound") {
                            val p = profile
                            if (p != null) {
                                val currentId = remember(revision) { p.default_outbound_id }
                                val ids = ArrayList<Long>()
                                val labels = ArrayList<String>()
                                fun add(label: String, id: Long) {
                                    labels.add(label)
                                    ids.add(id)
                                }
                                add(OutboundIds.toName(OutboundIds.PROXY), OutboundIds.PROXY)
                                add(OutboundIds.toName(OutboundIds.DIRECT), OutboundIds.DIRECT)
                                add(OutboundIds.toName(OutboundIds.BLOCK), OutboundIds.BLOCK)
                                add(context.getString(R.string.route_outbound_no_exit), OutboundIds.WARP_BYPASS)
                                if (currentId > 0 && currentId !in ids) {
                                    add(
                                        servers[currentId]
                                            ?: context.getString(R.string.route_rule_missing_server, currentId),
                                        currentId,
                                    )
                                }
                                var index = ids.indexOf(currentId)
                                if (index < 0) {
                                    index = ids.size
                                    ids.add(currentId)
                                    labels.add(outboundLabel(context, currentId, servers))
                                }
                                OverlayDropdownPreference(
                                    items = labels,
                                    selectedIndex = index,
                                    title = stringResource(R.string.route_profile_default_outbound),
                                    enabled = p.is_raw != true && !saving,
                                    onSelectedIndexChange = { i ->
                                        ids.getOrNull(i)?.let { id ->
                                            p.default_outbound_id = id
                                            changed()
                                        }
                                    },
                                )
                            }
                        }
                        item(key = "quick-switch") {
                            BasicComponent(
                                title = stringResource(R.string.route_profile_quick_switch),
                                summary = currentName ?: stringResource(R.string.route_profile_current),
                                enabled = !saving,
                                onClick = { openQuickPick() },
                            )
                        }
                    }
                }
            }
            if (profile?.is_raw != true) {
                item(key = "cat-remote") { PreferenceCategory(title = stringResource(R.string.route_profile_remote_source)) }
                item(key = "remote-card") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            item(key = "remote-toggle") {
                                SwitchPreference(
                                    checked = profile?.is_remote == true,
                                    onCheckedChange = { on ->
                                        profile?.let { p ->
                                            p.is_remote = on
                                            changed()
                                        }
                                    },
                                    title = stringResource(R.string.route_profile_remote_source),
                                    summary = stringResource(R.string.route_profile_remote_rules_note),
                                    enabled = !saving,
                                )
                            }
                            if (profile?.is_remote == true) {
                                item(key = "remote-url") {
                                    BasicComponent(
                                        title = stringResource(R.string.route_profile_url),
                                        summary = profile?.remote_url?.takeIf { it.isNotBlank() }
                                            ?: stringResource(R.string.route_profile_url_hint),
                                        enabled = !saving,
                                        onClick = { remoteUrlEdit = true },
                                    )
                                }
                                item(key = "remote-auto-update") {
                                    SwitchPreference(
                                        checked = profile?.auto_update == true,
                                        onCheckedChange = { on ->
                                            profile?.let { p ->
                                                p.auto_update = on
                                                changed()
                                            }
                                        },
                                        title = stringResource(R.string.route_profile_auto_update),
                                        summary = stringResource(R.string.route_profile_auto_update_sum),
                                        enabled = !saving,
                                    )
                                }
                                item(key = "remote-fetch") {
                                    BasicComponent(
                                        title = stringResource(
                                            if (fetching) R.string.route_profile_fetching else R.string.route_profile_fetch,
                                        ),
                                        enabled = !saving && !fetching,
                                        onClick = { fetchRemote() },
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "cat-dns") { PreferenceCategory(title = stringResource(R.string.route_dns_title)) }
                item(key = "dns-card") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            item(key = "dns-custom") {
                                SwitchPreference(
                                    checked = profile?.custom_dns == true,
                                    onCheckedChange = { on ->
                                        profile?.let { p ->
                                            p.custom_dns = on
                                            if (on && p.dns == null) p.dns = globalDns ?: RouteDns()
                                            changed()
                                        }
                                    },
                                    title = stringResource(R.string.route_dns_custom),
                                    summary = stringResource(R.string.route_dns_custom_sum),
                                    enabled = !saving,
                                )
                            }
                            if (profile?.custom_dns == true) {
                                val dns = currentDns()
                                item(key = "dns-remote") {
                                    BasicComponent(
                                        title = stringResource(R.string.remote_dns),
                                        summary = dns.remoteDns.ifBlank { stringResource(R.string.zz_ui_dash) },
                                        enabled = !saving,
                                        onClick = { dnsFieldEdit = RouteDnsField.Remote },
                                    )
                                }
                                item(key = "dns-remote-ipv6") {
                                    SwitchPreference(
                                        checked = dns.remoteDnsDisableIpv6,
                                        onCheckedChange = { updateDns { d -> d.copy(remoteDnsDisableIpv6 = it) } },
                                        title = stringResource(R.string.remote_dns_disable_ipv6),
                                        summary = stringResource(R.string.dns_disable_ipv6_sum),
                                        enabled = !saving,
                                    )
                                }
                                item(key = "dns-direct") {
                                    BasicComponent(
                                        title = stringResource(R.string.direct_dns),
                                        summary = dns.directDns.ifBlank { stringResource(R.string.zz_ui_dash) },
                                        enabled = !saving,
                                        onClick = { dnsFieldEdit = RouteDnsField.Direct },
                                    )
                                }
                                item(key = "dns-direct-ipv6") {
                                    SwitchPreference(
                                        checked = dns.directDnsDisableIpv6,
                                        onCheckedChange = { updateDns { d -> d.copy(directDnsDisableIpv6 = it) } },
                                        title = stringResource(R.string.direct_dns_disable_ipv6),
                                        summary = stringResource(R.string.dns_disable_ipv6_sum),
                                        enabled = !saving,
                                    )
                                }
                                item(key = "dns-final") {
                                    BasicComponent(
                                        title = stringResource(R.string.dns_final_out),
                                        summary = stringResource(
                                            if (dns.dnsFinalOut == "direct") R.string.direct_dns else R.string.remote_dns,
                                        ),
                                        enabled = !saving,
                                        onClick = {
                                            updateDns { d ->
                                                d.copy(dnsFinalOut = if (d.dnsFinalOut == "direct") "remote" else "direct")
                                            }
                                        },
                                    )
                                }
                                item(key = "dns-routing") {
                                    SwitchPreference(
                                        checked = dns.enableDnsRouting,
                                        onCheckedChange = { updateDns { d -> d.copy(enableDnsRouting = it) } },
                                        title = stringResource(R.string.enable_dns_routing),
                                        summary = stringResource(R.string.dns_routing_message),
                                        enabled = !saving,
                                    )
                                }
                                item(key = "dns-fake") {
                                    SwitchPreference(
                                        checked = dns.fakeDns,
                                        onCheckedChange = { updateDns { d -> d.copy(fakeDns = it) } },
                                        title = stringResource(R.string.enable_fakedns),
                                        summary = stringResource(R.string.fakedns_message),
                                        enabled = !saving,
                                    )
                                }
                                item(key = "dns-fake-ipv6") {
                                    SwitchPreference(
                                        checked = dns.fakeIpDisableIpv6,
                                        onCheckedChange = { updateDns { d -> d.copy(fakeIpDisableIpv6 = it) } },
                                        title = stringResource(R.string.fakeip_disable_ipv6),
                                        summary = stringResource(R.string.fakeip_disable_ipv6_sum),
                                        enabled = !saving && dns.fakeDns,
                                    )
                                }
                                item(key = "dns-note") {
                                    BasicComponent(summary = stringResource(R.string.route_dns_scope_note))
                                }
                            } else {
                                val global = globalDns
                                item(key = "dns-global") {
                                    BasicComponent(
                                        title = stringResource(R.string.route_dns_global),
                                        summary = global?.let {
                                            stringResource(R.string.route_dns_global_servers, it.remoteDns, it.directDns)
                                        } ?: stringResource(R.string.route_dns_global_sum),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item(key = "cat-rules") {
                PreferenceCategory(title = stringResource(R.string.route_profile_rules, rules.size))
            }
            rules.forEachIndexed { index, rule ->
                val ruleKey = ruleKeys.getOrElse(index) { "rule-$index" }
                item(key = ruleKey) {
                    val issues = ruleIssues[index].orEmpty()
                    val worst = issues.firstOrNull { it.severity == Severity.Error } ?: issues.firstOrNull()
                    val summary = buildString {
                        append(ruleActionText(context, rule, servers))
                        val conditions = RouteTexts.ruleConditions(context, rule, appLabels)
                        if (conditions.isNotEmpty()) append("\n").append(conditions)
                        if (worst != null) append("\n").append(RouteRuleChecks.describe(context, worst))
                    }
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            if (profile?.is_raw == true) {
                                // A desktop raw route is shown, never edited.
                                item(key = "rule-row-$ruleKey") {
                                    BasicComponent(title = rule.name, summary = summary)
                                }
                            } else {
                                item(key = "rule-row-$ruleKey") {
                                    SwitchPreference(
                                        checked = !rule.disabled,
                                        onCheckedChange = {
                                            rule.disabled = !it
                                            changed()
                                        },
                                        title = rule.name,
                                        summary = summary,
                                        enabled = rule.type != RuleType.ENDPOINT_PREFERRED_BY.id && !saving,
                                    )
                                }
                                item(key = "rule-actions-$ruleKey") {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        CouiCircleAction(
                                            icon = COUIIcons.ExpandLess,
                                            contentDescription = stringResource(R.string.move_up),
                                            enabled = !saving && index > 0,
                                            onClick = {
                                                profile?.rules?.let { list ->
                                                    list.add(index - 1, list.removeAt(index))
                                                }
                                                changed()
                                            },
                                        )
                                        CouiCircleAction(
                                            icon = COUIIcons.ExpandMore,
                                            contentDescription = stringResource(R.string.move_down),
                                            enabled = !saving && index < rules.size - 1,
                                            onClick = {
                                                profile?.rules?.let { list ->
                                                    list.add(index + 1, list.removeAt(index))
                                                }
                                                changed()
                                            },
                                        )
                                        CouiCircleAction(
                                            icon = COUIIcons.Edit,
                                            contentDescription = stringResource(R.string.edit),
                                            enabled = !saving,
                                            onClick = { onEditRule(index) },
                                        )
                                        CouiCircleAction(
                                            icon = COUIIcons.Delete,
                                            contentDescription = stringResource(R.string.delete),
                                            enabled = !saving,
                                            onClick = { deleteIndex = index },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (profile?.is_raw != true) {
                item(key = "add-rule") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            item(key = "add-rule-row") {
                                BasicComponent(
                                    title = stringResource(R.string.route_profile_add_rule),
                                    enabled = !saving,
                                    onClick = { onEditRule(-1) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ruleActionText(context: Context, rule: RouteRule, servers: Map<Long, String>): String {
    val action = rule.effectiveAction()
    return when (action) {
        "route", "bypass" -> "$action → " + outboundLabel(context, rule.outbound_id, servers)
        "reject" -> if (rule.reject_method.isBlank()) action else "$action (${rule.reject_method.trim()})"
        "resolve" -> if (rule.strategy.isBlank()) action else "$action (${rule.strategy.trim()})"
        else -> action
    }
}

/**
 * One route rule (the View editor's RouteRuleActivity): the rows of `route_rule_preferences.xml`, bound to
 * [DataStore.profileCacheStore] with [PreferenceBindingManager], plus the advanced group, the fragment/network-type
 * menus, validation and the app picker. Saves back into the [RouteDrafts] session and marks the profile dirty.
 */
@Composable
fun RouteRuleEditPage(
    routeId: Long,
    ruleIndex: Int,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onPickApps: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wifiFlow = rememberWifiPermissionState()
    val disposed = remember { AtomicBoolean(false) }
    val store = DataStore.profileCacheStore
    val pbm = remember {
        PreferenceBindingManager().apply {
            for (key in RULE_TEXT_KEYS + RULE_LIST_KEYS) text(key)
            for (key in RULE_BOOL_KEYS) bool(key)
        }
    }
    val sections = remember { SettingsXml.parse(context, R.xml.route_rule_preferences) }
    val rowByKey = remember(sections) {
        sections.flatMap { it.rows }.mapNotNull { row -> row.key?.let { it to row } }.toMap()
    }
    var revision by remember { mutableIntStateOf(0) }
    val draftsRevision by RouteDrafts.revision.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<RouteDrafts.Draft?>(null) }
    var session by remember { mutableStateOf<RouteDrafts.RuleSession?>(null) }
    var servers by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var catalog by remember { mutableStateOf<RuleSetCatalog?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var expanded by rememberSaveable(routeId, ruleIndex) { mutableStateOf(false) }
    var fragmentDelay by remember { mutableStateOf("") }
    var editRow by remember { mutableStateOf<SettingRow?>(null) }
    var ruleSetPick by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { disposed.set(true) } }

    LaunchedEffect(routeId, ruleIndex) {
        try {
            val d = RouteDrafts.get(routeId)
            if (d == null) {
                onBack()
                return@LaunchedEffect
            }
            if (!d.loaded) {
                val data = withContext(Dispatchers.IO) {
                    RouteServers.list() to RouteManager.catalog()
                }
                d.servers = data.first
                d.catalog = data.second
                d.loaded = true
            }
            if (disposed.get()) return@LaunchedEffect
            draft = d
            servers = d.servers.toMap()
            catalog = d.catalog
            val existing = d.session(ruleIndex) {
                RouteDrafts.RuleSession(
                    if (ruleIndex in d.profile.rules.indices) d.profile.rules[ruleIndex].copy()
                    else RouteRule().apply { name = RouteDrafts.nextRuleName(context, d.profile.rules) },
                )
            }
            session = existing
            fragmentDelay = existing.fragmentDelay
            dirty = existing.dirty
            if (!existing.initialized) {
                withContext(Dispatchers.IO) {
                    pbm.writeToCacheAll(existing.rule)
                    val mode = (if (existing.rule.tls_fragment) FRAGMENT_HANDSHAKE else 0) or
                        (if (existing.rule.tls_record_fragment) FRAGMENT_RECORDS else 0)
                    store.putString(FRAGMENT_KEY, mode.toString())
                }
                DataStore.dirty = false
                existing.initialized = true
            }
            loaded = true
            revision++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) errorText = e.message ?: e.toString()
        }
    }

    fun changed() {
        session?.dirty = true
        dirty = true
        DataStore.dirty = true
        revision++
    }

    /** Commits one of the rule's dropdown rows (the old View SimpleMenuPreference semantics + the TLS-fragment stash). */
    fun applyMenuValue(key: String, value: String) {
        if (saving) return
        if (key == FRAGMENT_KEY) {
            val newMode = value.toIntOrNull() ?: 0
            val handshake = newMode and FRAGMENT_HANDSHAKE != 0
            val delay = store.getString("tls_fragment_fallback_delay").orEmpty()
            if (!handshake && delay.isNotBlank()) {
                fragmentDelay = delay
                session?.fragmentDelay = delay
                store.putString("tls_fragment_fallback_delay", "")
            } else if (handshake && delay.isBlank() && fragmentDelay.isNotEmpty()) {
                store.putString("tls_fragment_fallback_delay", fragmentDelay)
                fragmentDelay = ""
                session?.fragmentDelay = ""
            }
        }
        store.putString(key, value)
        changed()
    }

    fun discardAndLeave() {
        if (saving) return
        session?.let { draft?.clearSession(ruleIndex) }
        DataStore.dirty = false
        onBack()
    }

    fun close() {
        if (saving) return
        if (dirty) confirmDiscard = true else discardAndLeave()
    }

    fun commitRuleSave(d: RouteDrafts.Draft, edited: RouteRule) {
        if (disposed.get()) {
            saving = false
            return
        }
        if (ruleIndex in d.profile.rules.indices) {
            d.profile.rules[ruleIndex] = edited
        } else {
            d.profile.rules.add(edited)
        }
        d.dirty = true
        d.clearSession(ruleIndex)
        DataStore.dirty = false
        RouteDrafts.bump()
        saving = false
        onSaved()
    }

    suspend fun saveRule() {
        val d = draft
        val s = session
        if (d == null || s == null) {
            saving = false
            return
        }
        val prepared = try {
            withContext(Dispatchers.IO) {
                val edited = s.rule.copy()
                pbm.fromCacheAll(edited)
                edited.name = edited.name.trim()
                if (edited.name.isBlank()) edited.name = RouteDrafts.nextRuleName(context, d.profile.rules)
                val mode = store.getString(FRAGMENT_KEY)?.toIntOrNull() ?: 0
                edited.tls_fragment = mode and FRAGMENT_HANDSHAKE != 0
                edited.tls_record_fragment = mode and FRAGMENT_RECORDS != 0
                val cat = d.catalog ?: RouteManager.catalog().also { d.catalog = it }
                // Validation exceptions must fail the save, not read as "no issues".
                val issues = edited.editorIssues(RuleEnv(cat, RuleEnv.storedProfiles()))
                val unknown = RouteRuleChecks.unknownRuleSets(edited.rule_set, cat)
                PreparedRule(edited, issues, unknown)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) {
                errorText = e.message ?: e.toString()
                saving = false
            }
            return
        }
        if (disposed.get()) {
            saving = false
            return
        }
        if (prepared.unknown.isNotEmpty()) {
            errorText = context.getString(R.string.route_rule_unknown_rule_sets, prepared.unknown.joinToString(", "))
            saving = false
            return
        }
        val errors = prepared.issues.filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) {
            errorText = errors.joinToString("\n") { RouteRuleChecks.describe(context, it) }
            saving = false
            return
        }
        val edited = prepared.rule
        val type = RuleType.ofId(edited.type)
        if (type != RuleType.CUSTOM && !edited.fitsType(type)) edited.type = RuleType.CUSTOM.id
        val usesWifi = edited.wifi_ssid.any { it.isNotBlank() } || edited.wifi_bssid.any { it.isNotBlank() }
        if (usesWifi && WifiStateAccess.status(context) != WifiStateAccess.Status.OK) {
            // RouteRuleActivity::finishWith: walk the Wi-Fi permission flow first; a refusal still saves the rule.
            wifiFlow.run { commitRuleSave(d, edited) }
        } else {
            commitRuleSave(d, edited)
        }
    }

    fun requestSave() {
        if (!loaded || saving || disposed.get()) return
        saving = true
        scope.launch {
            try {
                saveRule()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) {
                    errorText = e.message ?: e.toString()
                    saving = false
                }
            }
        }
    }

    // The configuration the row visibility and the advanced count follow, read from the bound store.
    val action = StoreValues.text(store, "action", "route")
    val outbound = StoreValues.text(store, "outbound_id").toLongOrNull() ?: OutboundIds.DIRECT
    val effective = if (action != "route") action else when (outbound) {
        OutboundIds.BLOCK -> "reject"
        OutboundIds.HIJACK_DNS -> "hijack-dns"
        else -> action
    }
    val mode = store.getString(FRAGMENT_KEY)?.toIntOrNull() ?: 0
    val routeOptions = effective == "route" || effective == "bypass" || effective == "route-options"

    fun visible(row: SettingRow): Boolean {
        val key = row.key ?: return true
        return when (key) {
            "outbound_id" -> action == "route" || action == "bypass"
            "reject_method", "no_drop" -> effective == "reject"
            "strategy" -> effective == "resolve"
            "sniff_override_dest" -> effective == "sniff"
            "override_address", "override_port", FRAGMENT_KEY -> routeOptions
            "tls_fragment_fallback_delay" -> routeOptions &&
                ((mode and FRAGMENT_HANDSHAKE) != 0 || store.getString(key).orEmpty().isNotBlank())
            in DESKTOP_ONLY_KEYS -> store.getString(key).orEmpty().isNotBlank()
            else -> true
        }
    }

    fun advancedCount(): Int = ADVANCED_KEYS.count { key ->
        val row = rowByKey[key] ?: return@count false
        if (!visible(row)) return@count false
        when {
            key == FRAGMENT_KEY -> (store.getString(FRAGMENT_KEY)?.toIntOrNull() ?: 0) != 0
            row.kind == SettingRow.Kind.SWITCH -> store.getBoolean(key, false)
            else -> store.getString(key).orEmpty().isNotBlank()
        }
    }

    fun summaryFor(row: SettingRow): String? = when (row.key) {
        "name" -> StoreValues.text(store, "name")
        "action" -> StoreValues.text(store, "action", "route")
        "outbound_id" -> outboundLabel(
            context,
            StoreValues.text(store, "outbound_id").toLongOrNull() ?: OutboundIds.DIRECT,
            servers,
        )
        FRAGMENT_KEY -> fragmentLabel(context, mode)
        "package_name" -> packageSummary(context, StoreValues.lines(store, "package_name"))
        "rule_set" -> summarize(StoreValues.lines(store, "rule_set").map { RuleSetLabels.shortName(it) }, 3)
        "network_type" -> networkTypeSummary(context, StoreValues.lines(store, "network_type"))
        else -> if (row.kind == SettingRow.Kind.LIST_TEXT) {
            summarize(StoreValues.lines(store, row.key.orEmpty()), 3)
        } else null
    }

    fun onClickFor(row: SettingRow): (() -> Unit)? {
        val key = row.key ?: return null
        return when (key) {
            "package_name" -> ({
                // The picker is a page of its own: mark the session now so its result is never dropped silently.
                session?.dirty = true
                dirty = true
                onPickApps(StoreValues.lines(store, "package_name"))
            })
            "network_type" -> null
            // The rule-set row opens the catalog picker; manual names and URLs stay reachable from its "custom" row.
            "rule_set" -> ({ ruleSetPick = true })
            in RULE_LIST_KEYS, "name", "override_address", "override_port", "tls_fragment_fallback_delay" ->
                ({ editRow = row })
            else -> null
        }
    }

    val uiRevision = revision + draftsRevision.toInt()
    // expandableGroup is a plain LazyListScope extension: resolve its strings here in composition.
    val advancedCountNow = if (loaded) advancedCount() else 0
    val advancedTitle = if (advancedCountNow > 0) {
        stringResource(R.string.route_rule_advanced_count, advancedCountNow)
    } else stringResource(R.string.route_rule_advanced)
    val advancedSummary = stringResource(
        if (expanded) R.string.route_rule_advanced_hide else R.string.route_rule_advanced_show,
    )

    BackHandler(enabled = loaded) { if (!saving) close() }

    CouiPage(
        title = stringResource(R.string.route_rule_title),
        modifier = modifier,
        onBack = { close() },
        wide = isWideWindow(),
        actions = {
            CouiCircleAction(
                icon = COUIIcons.Ok,
                contentDescription = stringResource(R.string.save),
                enabled = loaded && !saving,
                container = true,
                onClick = { requestSave() },
            )
        },
        overlays = {
            val wifiPrompt = wifiFlow.prompt
            if (wifiPrompt != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.wifi_permission_title),
                    summary = stringResource(wifiPrompt.message),
                    confirmText = stringResource(wifiPrompt.positive),
                    cancelText = stringResource(R.string.not_now),
                    onConfirm = { wifiFlow.confirm() },
                    onDismiss = { wifiFlow.dismiss() },
                )
            }
            val edit = editRow
            if (edit != null) {
                val key = edit.key.orEmpty()
                CouiTextInputDialog(
                    title = edit.title,
                    initial = store.getString(key).orEmpty(),
                    summary = edit.dialogMessage ?: edit.summary,
                    // Every other list row is newline-separated: one line per value needs the multi-line field.
                    multiline = key in RULE_LIST_KEYS,
                    onDismiss = { editRow = null },
                    onSave = { text ->
                        store.putString(key, normalizeListValue(key, text))
                        changed()
                    },
                )
            }
            if (ruleSetPick) {
                RuleSetPickerDialog(
                    initial = StoreValues.lines(store, "rule_set"),
                    onDismiss = { ruleSetPick = false },
                    onSave = { values ->
                        store.putString("rule_set", normalizeListValue("rule_set", values.joinToString("\n")))
                        changed()
                        ruleSetPick = false
                    },
                )
            }
            if (confirmDiscard) {
                UnsavedChangesDialog(
                    onSave = {
                        if (!saving) {
                            confirmDiscard = false
                            requestSave()
                        }
                    },
                    onDiscard = {
                        if (!saving) {
                            confirmDiscard = false
                            discardAndLeave()
                        }
                    },
                    onCancel = { if (!saving) confirmDiscard = false },
                )
            }
            val message = errorText
            if (message != null) {
                CouiMessageDialog(
                    title = stringResource(R.string.route_rule_invalid_title),
                    message = message,
                    onDismiss = { errorText = null },
                )
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
        } else {
            // The advanced conditions fold into the official expandable group (header + animated
            // content); the titled sections stay plain cards above it.
            val advancedRows = sections.filter { it.title == null }.flatMap { section ->
                section.rows.filter { visible(it) }
            }.filter { it.key != "advancedToggle" }
            sections.forEachIndexed { si, section ->
                val toggle = section.rows.any { it.key == "advancedToggle" }
                if (toggle || section.title == null) return@forEachIndexed
                item(key = "cat-$si") { PreferenceCategory(title = section.title!!) }
                item(key = "card-$si") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            section.rows.forEachIndexed { ri, row ->
                                if (!visible(row)) return@forEachIndexed
                                val rowKey = row.key
                                if (rowKey != null && rowKey in RULE_MENU_KEYS) {
                                    item(key = "r-$si-$rowKey") {
                                        RuleMenuPreference(
                                            row = row,
                                            store = store,
                                            revision = uiRevision,
                                            servers = servers,
                                            enabled = !saving,
                                            onPick = { key, value -> applyMenuValue(key, value) },
                                        )
                                    }
                                } else if (rowKey == "network_type") {
                                    item(key = "r-$si-network_type") {
                                        NetworkTypeRow(store, uiRevision, ::changed)
                                    }
                                } else {
                                    item(key = "r-$si-${rowKey ?: ri}") {
                                        StoreSettingRow(
                                            row = row,
                                            store = store,
                                            revision = uiRevision.toLong(),
                                            summaryOverride = summaryFor(row),
                                            onClick = onClickFor(row),
                                            onCheckedChange = if (row.kind == SettingRow.Kind.SWITCH) {
                                                { value ->
                                                    row.key?.let { store.putBoolean(it, value) }
                                                    changed()
                                                }
                                            } else null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            expandableGroup(
                key = "rule-advanced",
                title = advancedTitle,
                summary = advancedSummary,
                expanded = expanded,
                onExpandedChange = { expanded = it },
            ) {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        advancedRows.forEachIndexed { ri, row ->
                            val rowKey = row.key
                            if (rowKey != null && rowKey in RULE_MENU_KEYS) {
                                item(key = "adv-$rowKey") {
                                    RuleMenuPreference(
                                        row = row,
                                        store = store,
                                        revision = uiRevision,
                                        servers = servers,
                                        enabled = !saving,
                                        onPick = { key, value -> applyMenuValue(key, value) },
                                    )
                                }
                            } else if (rowKey == "network_type") {
                                item(key = "adv-network_type") {
                                    NetworkTypeRow(store, uiRevision, ::changed)
                                }
                            } else {
                                item(key = "adv-${rowKey ?: ri}") {
                                    StoreSettingRow(
                                        row = row,
                                        store = store,
                                        revision = uiRevision.toLong(),
                                        summaryOverride = summaryFor(row),
                                        onClick = onClickFor(row),
                                        onCheckedChange = if (row.kind == SettingRow.Kind.SWITCH) {
                                            { value ->
                                                row.key?.let { store.putBoolean(it, value) }
                                                changed()
                                            }
                                        } else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A rule's simple-menu row as a COUI dropdown: labels from [menuOptions], values written through [onPick]. */
@Composable
private fun RuleMenuPreference(
    row: SettingRow,
    store: PreferenceDataStore,
    revision: Int,
    servers: Map<Long, String>,
    enabled: Boolean,
    onPick: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val key = row.key ?: return
    val (labels, values, current) = remember(revision, key, servers) {
        val options = menuOptions(context, key, row, store, servers)
        Triple(options.first, options.second, StoreValues.text(store, key, row.defaultValue))
    }
    val index = values.indexOf(current)
    val items = if (index >= 0) labels else labels + current
    OverlayDropdownPreference(
        items = items,
        selectedIndex = if (index >= 0) index else items.lastIndex,
        title = row.title,
        enabled = enabled,
        onSelectedIndexChange = { i -> values.getOrNull(i)?.let { value -> onPick(key, value) } },
    )
}

/** The network-type row: sing-box's constant/cellular/ethernet/other, stored newline-separated. */
@Composable
private fun NetworkTypeRow(
    store: PreferenceDataStore,
    revision: Int,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val values = RouteRule.NETWORK_TYPES
    val labels = context.resources.getStringArray(R.array.route_rule_network_type_entries)
    val selected = remember(revision) {
        StoreValues.lines(store, "network_type")
            .mapNotNull { value -> values.indexOf(value).takeIf { it >= 0 } }
            .toSet()
    }
    MultiSelectListPreference(
        entries = labels.map { ListPreferenceEntry(text = it) },
        selectedIndices = selected,
        onSelectedIndicesChange = { set: Set<Int> ->
            store.putString("network_type", values.filterIndexed { i, _ -> i in set }.joinToString("\n"))
            onChanged()
        },
        title = stringResource(R.string.route_rule_network_type),
        summary = networkTypeSummary(context, StoreValues.lines(store, "network_type")),
        confirmButtonText = stringResource(android.R.string.ok),
        cancelButtonText = stringResource(android.R.string.cancel),
    )
}

/** A one-button message dialog (validation errors). */
@Composable
private fun CouiMessageDialog(title: String, message: String, onDismiss: () -> Unit) {
    CouiOverlayDialog(
        title = title,
        summary = message,
        onDismissRequest = onDismiss,
    ) {
        DialogButtonBar(
            negative = null,
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok), recommended = true, onClick = onDismiss,
            ),
        )
    }
}

/** The validated fields of one rule save, produced off the main thread. */
private class PreparedRule(
    val rule: RouteRule,
    val issues: List<RuleIssue>,
    val unknown: List<String>,
)

/** One explanatory dialog of the Wi-Fi permission walk-through. */
private class WifiPrompt(val message: Int, val positive: Int, val action: () -> Unit)

/**
 * Compose equivalent of [io.nekohasekai.sagernet.ui.WifiPermissionFlow]: foreground location, then background
 * location, then location services, with the same dialogs and settings fallbacks. A call while a walk-through runs is
 * dropped; [run]'s callback always fires once (with false on a refusal) so the caller can finish its save as the
 * legacy RouteRuleActivity does.
 */
private class WifiFlowState(
    private val context: Context,
    private val activity: ComponentActivity?,
) {
    var prompt by mutableStateOf<WifiPrompt?>(null)
    var foregroundResult by mutableStateOf<Map<String, Boolean>?>(null)
    var backgroundResult by mutableStateOf<Boolean?>(null)
    var settingsResult by mutableStateOf(false)

    var launchForeground: ((Array<String>) -> Unit)? = null
    var launchBackground: ((String) -> Unit)? = null
    var launchSettings: ((Intent) -> Unit)? = null

    private var pendingDone: ((Boolean) -> Unit)? = null
    private var step: WifiStateAccess.Status? = null

    fun onForeground(result: Map<String, Boolean>) {
        foregroundResult = result
    }

    fun onBackground(result: Boolean) {
        backgroundResult = result
    }

    fun onSettings() {
        settingsResult = true
    }

    fun consumeForeground() {
        if (foregroundResult != null) {
            foregroundResult = null
            afterRequest(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun consumeBackground() {
        if (backgroundResult != null) {
            backgroundResult = null
            afterRequest(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    fun consumeSettings() {
        if (settingsResult) {
            settingsResult = false
            next()
        }
    }

    fun run(onDone: (Boolean) -> Unit) {
        if (pendingDone != null) return
        pendingDone = onDone
        step = null
        next()
    }

    fun confirm() {
        val current = prompt ?: return
        prompt = null
        current.action()
    }

    fun dismiss() {
        finish(false)
    }

    private fun finish(granted: Boolean) {
        step = null
        if (granted) {
            // A running service re-reads the Wi-Fi state and drops its warning.
            context.sendBroadcast(Intent(Action.REFRESH_WIFI_STATE).setPackage(context.packageName))
        }
        val callback = pendingDone
        pendingDone = null
        prompt = null
        callback?.invoke(granted)
    }

    private fun next() {
        val act = activity
        if (act == null || act.isFinishing || act.isDestroyed) {
            finish(false)
            return
        }
        val status = WifiStateAccess.status(act)
        if (status == WifiStateAccess.Status.OK) {
            finish(true)
            return
        }
        if (status == step) {
            finish(false)
            return
        }
        step = status
        when (status) {
            WifiStateAccess.Status.NEED_FOREGROUND -> explain(
                R.string.wifi_permission_message, R.string.wifi_permission_continue,
            ) {
                val launcher = launchForeground
                if (launcher == null) {
                    finish(false)
                } else {
                    try {
                        launcher(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    } catch (_: ActivityNotFoundException) {
                        finish(false)
                    } catch (_: SecurityException) {
                        finish(false)
                    }
                }
            }
            WifiStateAccess.Status.NEED_BACKGROUND -> explain(
                R.string.wifi_permission_background_message, R.string.wifi_permission_continue,
            ) {
                val launcher = launchBackground
                if (launcher == null) {
                    finish(false)
                } else {
                    try {
                        launcher(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } catch (_: ActivityNotFoundException) {
                        finish(false)
                    } catch (_: SecurityException) {
                        finish(false)
                    }
                }
            }
            WifiStateAccess.Status.LOCATION_OFF -> explain(
                R.string.wifi_location_off_message, R.string.location_settings,
            ) {
                openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            WifiStateAccess.Status.OK -> Unit
        }
    }

    private fun afterRequest(permission: String) {
        val act = activity
        if (act == null || act.isFinishing || act.isDestroyed) {
            finish(false)
            return
        }
        if (WifiStateAccess.status(act) == step && !act.shouldShowRequestPermissionRationale(permission)) {
            explain(R.string.wifi_permission_settings_message, R.string.open_app_settings) {
                openSettings(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", act.packageName, null)),
                )
            }
        } else {
            next()
        }
    }

    private fun explain(message: Int, positive: Int, action: () -> Unit) {
        prompt = WifiPrompt(message, positive, action)
    }

    private fun openSettings(intent: Intent) {
        val launcher = launchSettings
        if (launcher == null) {
            finish(false)
            return
        }
        try {
            launcher(intent)
        } catch (_: ActivityNotFoundException) {
            finish(false)
        } catch (_: SecurityException) {
            finish(false)
        }
    }
}

@Composable
private fun rememberWifiPermissionState(): WifiFlowState {
    val context = LocalContext.current
    val activity = context.findActivity()
    val state = remember(context, activity) { WifiFlowState(context, activity) }
    val foreground = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { state.onForeground(it) }
    val background = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { state.onBackground(it) }
    val settings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { state.onSettings() }
    state.launchForeground = { foreground.launch(it) }
    state.launchBackground = { background.launch(it) }
    state.launchSettings = { settings.launch(it) }
    LaunchedEffect(state.foregroundResult) { state.consumeForeground() }
    LaunchedEffect(state.backgroundResult) { state.consumeBackground() }
    LaunchedEffect(state.settingsResult) { state.consumeSettings() }
    return state
}

private fun Context.findActivity(): ComponentActivity? {
    var current: Context = this
    while (true) {
        if (current is ComponentActivity) return current
        current = (current as? ContextWrapper)?.baseContext ?: return null
    }
}
