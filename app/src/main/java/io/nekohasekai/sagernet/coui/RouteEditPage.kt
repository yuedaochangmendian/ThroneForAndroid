package io.nekohasekai.sagernet.coui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceDataStore
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.expandableGroup
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.ExpandLess
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.ListPreferenceEntry
import io.github.suqi8.coui.kmp.preference.MultiSelectListPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.route.OutboundIds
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
import io.nekohasekai.sagernet.validation.Severity
import io.nekohasekai.sagernet.validation.Validation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.matsuri.nb4a.proxy.PreferenceBindingManager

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

/**
 * The in-memory edit state between the route profile list, its rule editor and the app picker, mirroring the View
 * editor's "edits stay in memory until Apply". Keyed by route id (0 for a new profile). Rule sessions keep the
 * store bound to a rule while the rule editor is off screen (the app picker is a navigation entry of its own).
 */
object RouteDrafts {

    class RuleSession(val rule: RouteRule) {
        var initialized = false
        var dirty = false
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
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val draftRevision by RouteDrafts.revision.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var profile by remember { mutableStateOf<RouteProfile?>(null) }
    var servers by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var catalog by remember { mutableStateOf<RuleSetCatalog?>(null) }
    var appLabels by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var dirty by remember { mutableStateOf(false) }
    var nameEdit by remember { mutableStateOf(false) }
    var outboundPick by remember { mutableStateOf(false) }
    var quickPick by remember { mutableStateOf(false) }
    var deleteIndex by remember { mutableStateOf<Int?>(null) }
    var confirmClose by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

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
        val data = withContext(Dispatchers.IO) { loadRouteDraft(context, routeId) }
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
    }

    fun changed() {
        dirty = true
        RouteDrafts.get(routeId)?.let { it.dirty = true }
        revision++
    }

    fun closeNow() {
        RouteDrafts.remove(routeId)
        onBack()
    }

    fun applyProfile() {
        val p = profile ?: return
        if (saving) return
        saving = true
        scope.launch {
            val errors = ArrayList<String>()
            val nameProblem = Validation.required(p.name)
            if (nameProblem.isNotEmpty()) errors.add("${context.getString(R.string.route_profile_name)}: $nameProblem")
            val env = RuleEnv(catalog, RuleEnv.storedProfiles())
            for (rule in p.rules) {
                if (rule.type == RuleType.ENDPOINT_PREFERRED_BY.id) continue
                val issues = runCatching { rule.editorIssues(env) }.getOrDefault(emptyList())
                for (issue in issues.filter { it.severity == Severity.Error }) {
                    val label = context.getString(
                        R.string.validation_route_rule_attr, rule.name, RouteRuleChecks.label(context, issue.attr),
                    )
                    errors.add("$label: ${issue.message}")
                }
            }
            if (errors.isNotEmpty()) {
                errorText = errors.joinToString("\n")
                saving = false
                return@launch
            }
            p.name = p.name.trim()
            val custom = RuleType.CUSTOM.id
            val kept = p.rules.filterNot { it.isEmpty() && !(it.disabled && it.type == custom) }
            val toSave = p.copy().apply { rules = kept.toMutableList() }
            withContext(Dispatchers.IO) { RouteManager.save(toSave) }
            RouteDrafts.remove(routeId)
            RouteDrafts.bump()
            dirty = false
            saving = false
            onSaved()
        }
    }

    val rules = profile?.rules.orEmpty()
    val currentName = remember(draftRevision, revision, quickPick) {
        runCatching { RouteManager.usable().firstOrNull { it.id == DataStore.currentRouteId }?.name }.getOrNull()
    }
    val env = remember(catalog, draftRevision) {
        catalog?.let { RuleEnv(it, RuleEnv.storedProfiles()) }
    }

    CouiPage(
        title = stringResource(R.string.route_profile_title),
        modifier = modifier,
        subtitle = profile?.name.orEmpty(),
        onBack = { if (dirty) confirmClose = true else closeNow() },
        wide = isWideWindow(),
        snackbarHostState = snackbar,
        actions = {
            if (profile != null && profile?.is_raw != true) {
                CouiCircleAction(
                    icon = COUIIcons.Ok,
                    contentDescription = stringResource(R.string.apply),
                    enabled = !saving,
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
            if (outboundPick) {
                val p = profile
                if (p != null) {
                    val labels = ArrayList<String>()
                    val ids = ArrayList<Long>()
                    fun add(label: String, id: Long) {
                        labels.add(label); ids.add(id)
                    }
                    add(OutboundIds.toName(OutboundIds.PROXY), OutboundIds.PROXY)
                    add(OutboundIds.toName(OutboundIds.DIRECT), OutboundIds.DIRECT)
                    add(OutboundIds.toName(OutboundIds.BLOCK), OutboundIds.BLOCK)
                    add(context.getString(R.string.route_outbound_no_exit), OutboundIds.WARP_BYPASS)
                    if (p.default_outbound_id > 0 && p.default_outbound_id !in ids) {
                        add(
                            servers[p.default_outbound_id]
                                ?: context.getString(R.string.route_rule_missing_server, p.default_outbound_id),
                            p.default_outbound_id,
                        )
                    }
                    CouiChoiceDialog(
                        show = true,
                        title = stringResource(R.string.route_profile_default_outbound),
                        items = labels,
                        onPick = { i ->
                            p.default_outbound_id = ids[i]
                            changed()
                            outboundPick = false
                        },
                        onDismiss = { outboundPick = false },
                    )
                }
            }
            if (quickPick) {
                val list = runCatching { RouteManager.usable() }.getOrDefault(emptyList())
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.route_profile_quick_switch),
                    items = list.map { it.name.ifBlank { "#${it.id}" } },
                    onPick = { i ->
                        quickPick = false
                        val picked = list.getOrNull(i)
                        if (picked != null && picked.id != DataStore.currentRouteId) {
                            scope.launch {
                                val kept = runCatching { RouteQuickSwitch.switchTo(picked.id) }.getOrNull()
                                val message = context.getString(
                                    R.string.route_switched, picked.name.ifBlank { "#${picked.id}" },
                                ) + if (kept != null) "\n" + context.getString(R.string.route_group_keeps_own, kept) else ""
                                snackbar.showSnackbar(message)
                                revision++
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
                        profile?.rules?.let { list ->
                            if (target in list.indices) {
                                list.removeAt(target)
                                changed()
                            }
                        }
                        deleteIndex = null
                    },
                    onDismiss = { deleteIndex = null },
                )
            }
            if (confirmClose) {
                UnsavedChangesDialog(
                    onSave = { confirmClose = false; applyProfile() },
                    onDiscard = { confirmClose = false; closeNow() },
                    onCancel = { confirmClose = false },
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
            item(key = "loading") { BasicComponent(title = "…") }
        } else {
            item(key = "cat-profile") { PreferenceCategory(title = stringResource(R.string.route_profile_title)) }
            item(key = "profile-card") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "name") {
                            BasicComponent(
                                title = stringResource(R.string.route_profile_name),
                                summary = profile?.name?.ifBlank { stringResource(R.string.route_profile_name) },
                                enabled = profile?.is_raw != true,
                                onClick = { nameEdit = true },
                            )
                        }
                        item(key = "default-outbound") {
                            BasicComponent(
                                title = stringResource(R.string.route_profile_default_outbound),
                                summary = outboundLabel(
                                    context,
                                    profile?.default_outbound_id ?: OutboundIds.PROXY,
                                    servers,
                                ),
                                enabled = profile?.is_raw != true,
                                onClick = { outboundPick = true },
                            )
                        }
                        item(key = "quick-switch") {
                            BasicComponent(
                                title = stringResource(R.string.route_profile_quick_switch),
                                summary = currentName ?: stringResource(R.string.route_profile_current),
                                onClick = { quickPick = true },
                            )
                        }
                    }
                }
            }
            item(key = "cat-rules") {
                PreferenceCategory(title = stringResource(R.string.route_profile_rules, rules.size))
            }
            rules.forEachIndexed { index, rule ->
                item(key = "rule-$index") {
                    val issues = remember(revision, draftRevision, rule.disabled) {
                        env?.let { envValue -> runCatching { rule.editorIssues(envValue) }.getOrDefault(emptyList()) }
                            ?: emptyList<RuleIssue>()
                    }
                    val worst = issues.firstOrNull { it.severity == Severity.Error } ?: issues.firstOrNull()
                    val summary = buildString {
                        append(ruleActionText(context, rule, servers))
                        val conditions = RouteTexts.ruleConditions(context, rule, appLabels)
                        if (conditions.isNotEmpty()) append("\n").append(conditions)
                        if (worst != null) append("\n").append(RouteRuleChecks.describe(context, worst))
                    }
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                        CardListGroup {
                            if (profile?.is_raw == true) {
                                // A desktop raw route is shown, never edited.
                                item(key = "rule-row-$index") {
                                    BasicComponent(title = rule.name, summary = summary)
                                }
                            } else {
                                item(key = "rule-row-$index") {
                                    io.github.suqi8.coui.kmp.preference.SwitchPreference(
                                        checked = !rule.disabled,
                                        onCheckedChange = {
                                            rule.disabled = !it
                                            changed()
                                        },
                                        title = rule.name,
                                        summary = summary,
                                        enabled = rule.type != RuleType.ENDPOINT_PREFERRED_BY.id,
                                    )
                                }
                                item(key = "rule-actions-$index") {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        CouiCircleAction(
                                            icon = COUIIcons.ExpandLess,
                                            contentDescription = stringResource(R.string.move_up),
                                            enabled = index > 0,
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
                                            enabled = index < rules.size - 1,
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
                                            onClick = { onEditRule(index) },
                                        )
                                        CouiCircleAction(
                                            icon = COUIIcons.Delete,
                                            contentDescription = stringResource(R.string.delete),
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
    var expanded by remember { mutableStateOf(false) }
    var fragmentDelay by remember { mutableStateOf("") }
    var menuKey by remember { mutableStateOf<String?>(null) }
    var editRow by remember { mutableStateOf<SettingRow?>(null) }
    var ruleSetPick by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(routeId, ruleIndex) {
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
        dirty = existing.dirty
        if (!existing.initialized) {
            pbm.writeToCacheAll(existing.rule)
            val mode = (if (existing.rule.tls_fragment) FRAGMENT_HANDSHAKE else 0) or
                (if (existing.rule.tls_record_fragment) FRAGMENT_RECORDS else 0)
            store.putString(FRAGMENT_KEY, mode.toString())
            DataStore.dirty = false
            existing.initialized = true
        }
        loaded = true
        revision++
    }

    fun changed() {
        session?.dirty = true
        dirty = true
        DataStore.dirty = true
        revision++
    }

    fun discardAndLeave() {
        session?.let { draft?.clearSession(ruleIndex) }
        DataStore.dirty = false
        onBack()
    }

    fun close() {
        if (dirty) confirmDiscard = true else discardAndLeave()
    }

    suspend fun saveRule() {
        val d = draft ?: return
        val s = session ?: return
        val edited = s.rule.copy()
        pbm.fromCacheAll(edited)
        edited.name = edited.name.trim()
        if (edited.name.isBlank()) edited.name = RouteDrafts.nextRuleName(context, d.profile.rules)
        val mode = store.getString(FRAGMENT_KEY)?.toIntOrNull() ?: 0
        edited.tls_fragment = mode and FRAGMENT_HANDSHAKE != 0
        edited.tls_record_fragment = mode and FRAGMENT_RECORDS != 0
        val result = withContext(Dispatchers.IO) {
            val cat = d.catalog ?: RouteManager.catalog().also { d.catalog = it }
            val issues = runCatching {
                edited.editorIssues(RuleEnv(cat, RuleEnv.storedProfiles()))
            }.getOrDefault(emptyList())
            issues to RouteRuleChecks.unknownRuleSets(edited.rule_set, cat)
        }
        if (result.second.isNotEmpty()) {
            errorText = context.getString(R.string.route_rule_unknown_rule_sets, result.second.joinToString(", "))
            return
        }
        val errors = result.first.filter { it.severity == Severity.Error }
        if (errors.isNotEmpty()) {
            errorText = errors.joinToString("\n") { RouteRuleChecks.describe(context, it) }
            return
        }
        val type = RuleType.ofId(edited.type)
        if (type != RuleType.CUSTOM && !edited.fitsType(type)) edited.type = RuleType.CUSTOM.id
        if (ruleIndex in d.profile.rules.indices) {
            d.profile.rules[ruleIndex] = edited
        } else {
            d.profile.rules.add(edited)
        }
        d.dirty = true
        d.clearSession(ruleIndex)
        DataStore.dirty = false
        RouteDrafts.bump()
        onSaved()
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
            "action", "outbound_id", "reject_method", "strategy", "network", "protocol", "ip_version", FRAGMENT_KEY ->
                ({ menuKey = key })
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

    CouiPage(
        title = stringResource(R.string.route_rule_title),
        modifier = modifier,
        onBack = { close() },
        wide = isWideWindow(),
        actions = {
            CouiCircleAction(
                icon = COUIIcons.Ok,
                contentDescription = stringResource(R.string.save),
                container = true,
                onClick = { scope.launch { saveRule() } },
            )
        },
        overlays = {
            val key = menuKey
            if (key != null) {
                val row = rowByKey[key]
                val options = menuOptions(context, key, row, store, servers)
                CouiChoiceDialog(
                    show = true,
                    title = row?.title ?: key,
                    items = options.first,
                    onPick = { i ->
                        val value = options.second.getOrNull(i)
                        if (value != null) {
                            if (key == FRAGMENT_KEY) {
                                val newMode = value.toIntOrNull() ?: 0
                                val handshake = newMode and FRAGMENT_HANDSHAKE != 0
                                val delay = store.getString("tls_fragment_fallback_delay").orEmpty()
                                if (!handshake && delay.isNotBlank()) {
                                    fragmentDelay = delay
                                    store.putString("tls_fragment_fallback_delay", "")
                                } else if (handshake && delay.isBlank() && fragmentDelay.isNotEmpty()) {
                                    store.putString("tls_fragment_fallback_delay", fragmentDelay)
                                    fragmentDelay = ""
                                }
                            }
                            store.putString(key, value)
                            changed()
                        }
                        menuKey = null
                    },
                    onDismiss = { menuKey = null },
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
                    onSave = { confirmDiscard = false; scope.launch { saveRule() } },
                    onDiscard = { confirmDiscard = false; discardAndLeave() },
                    onCancel = { confirmDiscard = false },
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
            item(key = "loading") { BasicComponent(title = "…") }
        } else {
            // The advanced conditions fold into the official expandable group (header + animated
            // content); the titled sections stay plain cards above it.
            val advancedRows = sections.filter { it.title == null }.flatMap { section ->
                section.rows.filter { visible(it) }
            }
            sections.forEachIndexed { si, section ->
                val toggle = section.rows.any { it.key == "advancedToggle" }
                if (toggle || section.title == null) return@forEachIndexed
                item(key = "cat-$si") { PreferenceCategory(title = section.title!!) }
                item(key = "card-$si") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            section.rows.forEachIndexed { ri, row ->
                                if (!visible(row)) return@forEachIndexed
                                if (row.key == "network_type") {
                                    item(key = "r-$si-$ri-network_type") {
                                        NetworkTypeRow(store, uiRevision, ::changed)
                                    }
                                } else {
                                    item(key = "r-$si-$ri-${row.key}") {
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
                            if (row.key == "network_type") {
                                item(key = "adv-$ri-network_type") {
                                    NetworkTypeRow(store, uiRevision, ::changed)
                                }
                            } else {
                                item(key = "adv-$ri-${row.key}") {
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

/** Save / discard / cancel for a screen with unsaved edits. */
@Composable
private fun UnsavedChangesDialog(
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = stringResource(R.string.unsaved_changes_prompt),
        onDismissRequest = onCancel,
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = stringResource(R.string.discard), onClick = onDiscard),
            neutral = DialogButtonBarAction(text = stringResource(android.R.string.cancel), onClick = onCancel),
            positive = DialogButtonBarAction(text = stringResource(R.string.save), recommended = true, onClick = onSave),
        )
    }
}

/** A one-button message dialog (validation errors). */
@Composable
private fun CouiMessageDialog(title: String, message: String, onDismiss: () -> Unit) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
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
