package io.nekohasekai.sagernet.coui.page

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceDataStore
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.expandableGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.preference.ActivityDialogPreference
import io.github.suqi8.coui.kmp.preference.ListPreferenceEntry
import io.github.suqi8.coui.kmp.preference.MultiSelectListPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingSection
import io.nekohasekai.sagernet.coui.state.SettingsXml
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.CouiTextInputDialog
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.StoreSettingRow
import io.nekohasekai.sagernet.coui.ui.UnsavedChangesDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.database.SendHwid
import io.nekohasekai.sagernet.database.SubHttpVersion
import io.nekohasekai.sagernet.database.SubscriptionOptions
import io.nekohasekai.sagernet.database.SubTlsVersion
import io.nekohasekai.sagernet.database.SubUserInfo
import io.nekohasekai.sagernet.group.CountryRules
import io.nekohasekai.sagernet.group.DeviceDetails
import io.nekohasekai.sagernet.group.RequestIdentity
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.group.SubscriptionNameFilter
import io.nekohasekai.sagernet.group.SubscriptionScheduler
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.settings.SettingChecks
import io.nekohasekai.sagernet.validation.Empty
import io.nekohasekai.sagernet.validation.Validation
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TYPE_BASIC = 0
private const val TYPE_SUBSCRIPTION = 1
private const val AUTO_SELECTOR = "autoselector"

private const val KEY_TYPE = "groupType"
private const val KEY_FRONT = "groupFrontProxyId"
private const val KEY_LANDING = "groupLandingProxyId"
private const val KEY_AUTO_CLEAR = "groupAutoClearUnavailable"
private const val KEY_ROUTE = "groupRouteId"
private const val KEY_SKIP_AUTO_UPDATE = "groupSkipAutoUpdate"
private const val KEY_IMPORT_ROUTE = "groupImportSubRoute"
private const val KEY_HIDE_CARD = "groupSubHideCard"
private const val KEY_ADVANCED_TOGGLE = "groupAdvancedToggle"
private const val KEY_USER_AGENT = "groupSubUserAgent"
private const val KEY_TLS_VERSION = "groupSubTlsVersion"
private const val KEY_HTTP_VERSION = "groupSubHttpVersion"
private const val KEY_UPDATE_INTERVAL = "groupSubUpdateInterval"
private const val KEY_SERVER_INTERVAL = "groupSubServerInterval"
private const val KEY_SEND_HWID = "groupSubSendHwid"
private const val KEY_HWID = "groupSubHwid"
private const val KEY_HWID_OS = "groupSubHwidOs"
private const val KEY_HWID_OS_VERSION = "groupSubHwidOsVersion"
private const val KEY_HWID_MODEL = "groupSubHwidModel"
private const val KEY_KEEP_WORKING = "groupSubKeepWorking"
private const val KEY_REMOVE_DUPLICATES = "groupSubRemoveDuplicates"
private const val KEY_REMOVE_INSECURE = "groupSubRemoveInsecure"
private const val KEY_REMOVE_INVALID = "groupSubRemoveInvalid"
private const val KEY_URL_TEST = "groupSubUrlTest"
private const val KEY_REMOVE_UNAVAILABLE = "groupSubRemoveUnavailable"
private const val KEY_SORT_BY_LATENCY = "groupSubSortByLatency"
private const val KEY_NAME_FILTER = "groupSubNameInclude"
private const val KEY_NAME_EXCLUDE = "groupSubNameExclude"
private const val KEY_TYPE_EXCLUDE = "groupSubTypeExclude"
private const val KEY_COUNTRY_FILTER = "groupSubCountryFilter"

private val HWID_KEYS = listOf(KEY_HWID, KEY_HWID_OS, KEY_HWID_OS_VERSION, KEY_HWID_MODEL)
private val OPTION_TEXT_KEYS = listOf(KEY_USER_AGENT) + HWID_KEYS
private val OPTION_BOOL_KEYS = listOf(
    KEY_KEEP_WORKING, KEY_REMOVE_DUPLICATES, KEY_REMOVE_INSECURE, KEY_REMOVE_INVALID, KEY_URL_TEST,
    KEY_REMOVE_UNAVAILABLE, KEY_SORT_BY_LATENCY,
)
private val OPTION_MENU_KEYS = listOf(KEY_TLS_VERSION, KEY_HTTP_VERSION, KEY_SERVER_INTERVAL)

/** The resolved global subscription identity, shown as the Advanced placeholders and the "Keep default" state. */
private class GroupDefaults(
    val userAgent: String = "",
    val device: DeviceDetails = DeviceDetails("", "", "", ""),
    val sendHwid: Boolean = false,
    val tlsVersion: SubTlsVersion = SubTlsVersion.AUTO,
    val httpVersion: SubHttpVersion = SubHttpVersion.AUTO,
    val autoUpdate: Int = 0,
    val respectServerInterval: Boolean = false,
    val serverIntervalHours: Int = 0,
)

private class ProfileChoice(val id: Long, val label: String, val autoSelector: Boolean)

/** Everything a settings row needs, created once per composition so lazy rows always read the current state. */
private class GroupRowContext(
    val context: Context,
    val store: PreferenceDataStore,
    val revision: Int,
    val editingId: Long,
    val summaries: Map<String, String>,
    val menuEntries: Map<String, Pair<List<String>, List<String>>>,
    val routeChoices: List<Pair<String, String>>,
    val routeTip: String,
    val noneLabel: String,
    val proxyLabels: Map<Long, String>,
    val proxyChoices: List<ProfileChoice>,
    val typeExcludeIds: List<String>,
    val typeExcludeLabels: List<String>,
    val excludeEmpty: String,
    val typeExcludeTip: String,
    val okLabel: String,
    val cancelLabel: String,
    val enabled: (SettingRow) -> Boolean,
    val onText: (SettingRow) -> Unit,
    val onMenuValue: (String, String) -> Unit,
    val onProxyPicked: (String, Int) -> Unit,
    val onSwitch: (String, Boolean) -> Unit,
    val onStringSet: (String, Set<String>) -> Unit,
)

/**
 * The Compose + COUI group editor: the rows of `group_preferences.xml` bound to [DataStore.profileCacheStore] while
 * editing, saved with the upstream DialogEditGroup / DialogEditGroupAdvanced semantics (URL reset, route only when
 * changed, the options through the same mapping). Replaces the View [io.nekohasekai.sagernet.ui.GroupSettingsActivity]
 * for every COUI entry point.
 */
@Composable
fun GroupEditPage(
    groupId: Long,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = DataStore.profileCacheStore
    val editingId = groupId
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val disposed = remember { AtomicBoolean(false) }

    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var defaults by remember { mutableStateOf(GroupDefaults()) }
    var routeChoices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var initialRoute by remember { mutableStateOf("-1") }
    var proxyLabels by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var groupCount by remember { mutableIntStateOf(0) }
    var unknownTypes by remember { mutableStateOf<List<String>>(emptyList()) }
    var loadedFront by remember { mutableLongStateOf(-1L) }
    var loadedLanding by remember { mutableLongStateOf(-1L) }

    var textRow by remember { mutableStateOf<SettingRow?>(null) }
    var proxyChoices by remember { mutableStateOf<List<ProfileChoice>>(emptyList()) }
    var deleteSummary by rememberSaveable { mutableStateOf<String?>(null) }
    var discardAsk by rememberSaveable { mutableStateOf(false) }

    val sections = remember { SettingsXml.parse(context, R.xml.group_preferences) }
    val commonTitle = stringResource(R.string.grp_common)
    val subscriptionTitle = stringResource(R.string.subscription)
    val filterTitle = stringResource(R.string.grp_filter)
    val advancedTitles = setOf(
        stringResource(R.string.grp_request),
        stringResource(R.string.grp_update),
        stringResource(R.string.grp_after_each_update),
    )

    fun writeString(key: String, value: String) {
        store.putString(key, value)
        DataStore.dirty = true
        revision++
    }

    fun writeBool(key: String, value: Boolean) {
        store.putBoolean(key, value)
        DataStore.dirty = true
        revision++
    }

    fun writeStringSet(key: String, values: Set<String>) {
        store.putStringSet(key, values.toMutableSet())
        DataStore.dirty = true
        revision++
    }

    /** dialog_edit_group.cpp accept + DialogEditGroupAdvanced::accept, behind one save. */
    fun save() {
        if (!loaded || saving || deleting || disposed.get()) return
        saving = true
        scope.launch {
            try {
                val initialRouteSnapshot = initialRoute
                val defaultsSnapshot = defaults
                val unknownTypesSnapshot = unknownTypes
                val loadedFrontSnapshot = loadedFront
                val loadedLandingSnapshot = loadedLanding
                val outcome = withContext(Dispatchers.IO) {
                    val isSubscription = DataStore.groupType == TYPE_SUBSCRIPTION
                    validateGroupSettings(context, store, isSubscription, defaultsSnapshot.sendHwid)?.let {
                        return@withContext GroupSaveOutcome.Error(it)
                    }
                    val group = if (editingId > 0) {
                        GroupRepo.get(editingId) ?: return@withContext GroupSaveOutcome.Missing
                    } else {
                        ProxyGroup()
                    }
                    val url = DataStore.subscriptionLink.trim()
                    // A basic group keeps no URL, even one typed before switching the type back.
                    val newUrl = if (isSubscription) url else ""
                    // What the old URL's server said no longer applies.
                    if (group.url != newUrl) {
                        group.subMetadata = SubUserInfo()
                        group.subLastUpdate = 0L
                        group.info = ""
                    }
                    group.name = DataStore.groupName.trim()
                    group.autoClearUnavailable = store.getBoolean(KEY_AUTO_CLEAR, false)
                    group.url = newUrl
                    group.skipAutoUpdate = store.getBoolean(KEY_SKIP_AUTO_UPDATE, false)
                    val options = optionsFromCache(store, unknownTypesSnapshot)
                    // New filters apply to an existing subscription right away.
                    val refreshNeeded = editingId > 0 && newUrl.isNotEmpty() && !group.archive &&
                        !group.subOptions.sameFilters(options)
                    group.subOptions = options
                    proxyId(store, KEY_FRONT).let { if (it != loadedFrontSnapshot) group.frontProxyId = it }
                    proxyId(store, KEY_LANDING).let { if (it != loadedLandingSnapshot) group.landingProxyId = it }
                    val pickedRoute = store.getString(KEY_ROUTE, initialRouteSnapshot) ?: initialRouteSnapshot
                    if (pickedRoute != initialRouteSnapshot) {
                        group.routeId = pickedRoute.toLongOrNull()?.takeIf { it > 0 } ?: -1L
                    }
                    group.importSubRoute = newUrl.isNotEmpty() && store.getBoolean(KEY_IMPORT_ROUTE, false)
                    if (editingId > 0) GroupRepo.save(group) else GroupRepo.add(group)
                    SubscriptionScheduler.schedule()
                    // GroupSettingsActivity: the running profile's group now resolves to another routing profile.
                    val running = RouteManager.runningRouteId()
                    val restartNeeded = editingId > 0 && running > 0L &&
                        ProfileManager.getProfile(ProfileManager.runningProfileId())?.groupId == editingId &&
                        RouteManager.resolveRouteId(group.routeId) != running
                    GroupSaveOutcome.Saved(refreshNeeded, restartNeeded)
                }
                if (disposed.get()) {
                    saving = false
                    return@launch
                }
                when (outcome) {
                    is GroupSaveOutcome.Error -> {
                        error = outcome.message
                        saving = false
                    }
                    GroupSaveOutcome.Missing -> {
                        error = context.getString(R.string.import_target_gone)
                        saving = false
                    }
                    is GroupSaveOutcome.Saved -> {
                        if (outcome.refreshNeeded) SubscriptionClient.refreshGroup(editingId, true)
                        if (outcome.restartNeeded && DataStore.serviceState.started) {
                            snackbar.showSnackbar(context.getString(R.string.need_reload))
                            ServiceBridge.reload()
                        }
                        DataStore.dirty = false
                        saving = false
                        onSaved()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) {
                    saving = false
                    error = e.message ?: e.toString()
                }
            }
        }
    }

    val requestBack: () -> Unit = {
        if (!saving && !deleting) {
            if (loaded && DataStore.dirty) discardAsk = true else onBack()
        }
    }
    BackHandler(enabled = loaded) { requestBack() }

    DisposableEffect(Unit) { onDispose { disposed.set(true) } }

    LaunchedEffect(groupId) {
        try {
            val data = withContext(Dispatchers.IO) {
                val group = if (editingId > 0) {
                    GroupRepo.get(editingId) ?: return@withContext null
                } else {
                    ProxyGroup()
                }
                // dialog_edit_group.cpp: "Global (current)", every usable routing profile, this subscription's own marked.
                val choices = ArrayList<Pair<String, String>>()
                choices += "-1" to context.getString(R.string.grp_route_profile_default, RouteManager.current().name)
                for (route in RouteManager.usable()) {
                    val name = route.name.ifBlank { "#" + route.id }
                    val owned = editingId > 0 && route.source_gid == editingId
                    choices += route.id.toString() to if (owned) {
                        context.getString(R.string.grp_route_profile_from_subscription, name)
                    } else {
                        name
                    }
                }
                val initRoute = group.routeId.toString().takeIf { id -> choices.any { it.first == id } } ?: "-1"
                // Stored type ids this build does not know are kept until unticked.
                val unknown = group.subOptions.typeExclude.filter { id ->
                    SubscriptionNameFilter.PROTOCOLS.none { it.id == id }
                }
                writeToCache(store, group, initRoute)
                val front = proxyId(store, KEY_FRONT)
                val landing = proxyId(store, KEY_LANDING)
                val labels = HashMap<Long, String>()
                for (key in listOf(KEY_FRONT, KEY_LANDING)) {
                    val id = proxyId(store, key)
                    if (id > 0) proxyLabel(id)?.let { labels[id] = it }
                }
                // The full-page front/landing picker lists every node; load them with the editor.
                val groupsById = GroupRepo.all().associateBy { it.id }
                val options = SagerDatabase.proxyDao.getAll().mapNotNull { profile ->
                    val g = groupsById[profile.groupId] ?: return@mapNotNull null
                    ProfileChoice(
                        profile.id,
                        "[" + g.displayName() + "] " + profile.displayName(),
                        profile.type == AUTO_SELECTOR,
                    )
                }.sortedBy { it.label }
                val count = GroupRepo.ids().size
                val identity = RequestIdentity.resolve(null)
                val defs = GroupDefaults(
                    userAgent = identity.userAgent,
                    device = identity.device,
                    sendHwid = identity.sendHwid,
                    tlsVersion = identity.tlsVersion,
                    httpVersion = identity.httpVersion,
                    autoUpdate = DataStore.subAutoUpdate,
                    respectServerInterval = DataStore.subRespectServerInterval,
                    serverIntervalHours = group.subInfo.serverInterval,
                )
                LoadedGroup(choices.toList(), initRoute, unknown, front, landing, labels, options, count, defs)
            }
            if (disposed.get()) return@LaunchedEffect
            if (data == null) {
                onBack()
                return@LaunchedEffect
            }
            routeChoices = data.routeChoices
            initialRoute = data.initialRoute
            unknownTypes = data.unknownTypes
            loadedFront = data.loadedFront
            loadedLanding = data.loadedLanding
            proxyLabels = data.proxyLabels
            proxyChoices = data.proxyChoices
            groupCount = data.groupCount
            defaults = data.defaults
            DataStore.dirty = false
            loaded = true
            revision++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) error = e.message ?: e.toString()
        }
    }

    // ---- derived row state -------------------------------------------------------------------------

    val hwidMode = SendHwid.of(store.getString(KEY_SEND_HWID, SendHwid.KEEP_DEFAULT.value.toString())?.toIntOrNull() ?: SendHwid.KEEP_DEFAULT.value)
    val hwidSent = hwidMode == SendHwid.ON || (hwidMode == SendHwid.KEEP_DEFAULT && defaults.sendHwid)
    val subscription = store.getString(KEY_TYPE, "0")?.toIntOrNull() == TYPE_SUBSCRIPTION

    val naLabel = stringResource(R.string.grp_not_available)
    val offLabel = stringResource(R.string.off)
    val onLabel = stringResource(R.string.on)
    val includeEmpty = stringResource(R.string.grp_filter_include_empty)
    val excludeEmpty = stringResource(R.string.grp_filter_exclude_empty)
    val typeExcludeTip = stringResource(R.string.grp_filter_type_exclude_tip)
    val okLabel = stringResource(android.R.string.ok)
    val cancelLabel = stringResource(android.R.string.cancel)

    val keepInterval = if (defaults.autoUpdate >= SubscriptionScheduler.MIN_INTERVAL_MINUTES) {
        context.getString(R.string.grp_keep_default_state, context.getString(R.string.auto_update_interval_sum, defaults.autoUpdate))
    } else {
        context.getString(R.string.grp_keep_default_state, offLabel)
    }

    val summaries: Map<String, String> = run {
        fun text(key: String) = store.getString(key, null).orEmpty()
        buildMap {
            put(KEY_USER_AGENT, text(KEY_USER_AGENT).ifEmpty { defaults.userAgent.ifEmpty { naLabel } })
            put(KEY_HWID, text(KEY_HWID).ifEmpty { defaults.device.hwid.ifEmpty { naLabel } })
            put(KEY_HWID_OS, text(KEY_HWID_OS).ifEmpty { defaults.device.os.ifEmpty { naLabel } })
            put(KEY_HWID_OS_VERSION, text(KEY_HWID_OS_VERSION).ifEmpty { defaults.device.osVersion.ifEmpty { naLabel } })
            put(KEY_HWID_MODEL, text(KEY_HWID_MODEL).ifEmpty { defaults.device.model.ifEmpty { naLabel } })
            val minutes = text(KEY_UPDATE_INTERVAL).trim().toIntOrNull() ?: 0
            put(
                KEY_UPDATE_INTERVAL,
                if (minutes > 0) context.getString(R.string.auto_update_interval_sum, minutes) else keepInterval,
            )
            put(KEY_NAME_FILTER, text(KEY_NAME_FILTER).ifEmpty { includeEmpty })
            put(KEY_NAME_EXCLUDE, text(KEY_NAME_EXCLUDE).ifEmpty { excludeEmpty })
        }
    }

    // The override menus mirror the View editor's dynamic entries: "Keep default (<resolved>)" first.
    val tlsNames = listOf(
        stringResource(R.string.sub_version_auto),
        stringResource(R.string.sub_tls_12),
        stringResource(R.string.sub_tls_13),
    )
    val httpNames = listOf(stringResource(R.string.sub_version_auto), stringResource(R.string.sub_http_11))
    val serverNames = listOf(
        stringResource(R.string.grp_server_interval_use),
        stringResource(R.string.grp_server_interval_ignore),
    )
    val globalOn = defaults.autoUpdate >= SubscriptionScheduler.MIN_INTERVAL_MINUTES
    val serverResolved = if (globalOn && defaults.respectServerInterval) 0 else 1
    val sendNames = listOf(onLabel, offLabel)
    val menuEntries: Map<String, Pair<List<String>, List<String>>> = mapOf(
        KEY_TLS_VERSION to (
            listOf(stringResource(R.string.grp_keep_default_state, tlsNames.getOrElse(defaults.tlsVersion.value) { tlsNames[0] })) +
                tlsNames to listOf("0", "1", "2", "3")
            ),
        KEY_HTTP_VERSION to (
            listOf(stringResource(R.string.grp_keep_default_state, httpNames.getOrElse(defaults.httpVersion.value) { httpNames[0] })) +
                httpNames to listOf("0", "1", "2")
            ),
        KEY_SERVER_INTERVAL to (
            listOf(stringResource(R.string.grp_keep_default_state, serverNames[serverResolved])) +
                serverNames to listOf("0", "1", "2")
            ),
        KEY_SEND_HWID to (
            listOf(stringResource(R.string.grp_keep_default_state, sendNames[if (defaults.sendHwid) 0 else 1])) +
                sendNames to listOf("0", "1", "2")
            ),
    )

    val advancedSetCount = OPTION_TEXT_KEYS.count { !store.getString(it, null).isNullOrBlank() } +
        OPTION_BOOL_KEYS.count { store.getBoolean(it, false) } +
        OPTION_MENU_KEYS.count { (store.getString(it, null)?.toIntOrNull() ?: 0) > 0 } +
        (if ((store.getString(KEY_UPDATE_INTERVAL, null)?.trim()?.toIntOrNull() ?: 0) > 0) 1 else 0) +
        (if (hwidMode != SendHwid.KEEP_DEFAULT) 1 else 0)

    val protocolIds = SubscriptionNameFilter.PROTOCOLS.map { it.id } + unknownTypes
    val protocolLabels = SubscriptionNameFilter.PROTOCOLS.map { context.getString(it.label) } + unknownTypes
    // expandableGroup is a plain LazyListScope extension: resolve its strings here in composition.
    val advancedTitle = if (advancedSetCount > 0) {
        stringResource(R.string.grp_advanced_count, advancedSetCount)
    } else stringResource(R.string.grp_advanced)
    val advancedSummary = stringResource(
        if (advanced) R.string.grp_advanced_hide else R.string.grp_advanced_show,
    )

    val enabledFor: (SettingRow) -> Boolean = { row ->
        when {
            row.key == KEY_TYPE -> editingId == 0L
            row.key in HWID_KEYS -> hwidSent
            row.dependency != null -> store.getBoolean(row.dependency.orEmpty(), false)
            else -> true
        }
    }

    val rowContext = GroupRowContext(
        context = context,
        store = store,
        revision = revision,
        editingId = editingId,
        summaries = summaries,
        menuEntries = menuEntries,
        routeChoices = routeChoices,
        routeTip = stringResource(R.string.grp_route_profile_tip),
        noneLabel = stringResource(R.string.grp_none),
        proxyLabels = proxyLabels,
        proxyChoices = proxyChoices,
        typeExcludeIds = protocolIds,
        typeExcludeLabels = protocolLabels,
        excludeEmpty = excludeEmpty,
        typeExcludeTip = typeExcludeTip,
        okLabel = okLabel,
        cancelLabel = cancelLabel,
        enabled = enabledFor,
        onText = { textRow = it },
        onMenuValue = { key, value -> writeString(key, value) },
        onProxyPicked = { key, i ->
            if (i == 0) {
                writeString(key, "-1")
            } else {
                val choice = proxyChoices.getOrNull(i - 1)
                if (choice != null && !choice.autoSelector) {
                    writeString(key, choice.id.toString())
                    proxyLabels = proxyLabels + (choice.id to choice.label)
                }
            }
        },
        onSwitch = { key, value -> writeBool(key, value) },
        onStringSet = { key, values -> writeStringSet(key, values) },
    )

    CouiPage(
        title = if (editingId > 0) stringResource(R.string.grp_edit_group) else stringResource(R.string.grp_new_group),
        subtitle = if (editingId > 0) ProxyGroup(name = DataStore.groupName).displayName() else "",
        modifier = modifier,
        onBack = requestBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
        actions = {
            val colors = COUITheme.colorScheme
            val canDelete = editingId > 0 && groupCount > 1
            if (canDelete) {
                IconButton(
                    enabled = !deleting && !saving,
                    onClick = {
                        if (editingId > 0 && !deleting && !saving && !disposed.get()) {
                            deleting = true
                            scope.launch {
                                try {
                                    val summary = withContext(Dispatchers.IO) {
                                        val name = ProxyGroup(name = DataStore.groupName.trim()).displayName()
                                        val warning = GroupRepo.hopWarning(ProfileManager.memberIds(editingId), editingId)
                                        name + warning
                                    }
                                    if (!disposed.get()) {
                                        deleteSummary = summary
                                        deleting = false
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    if (!disposed.get()) {
                                        error = e.message ?: e.toString()
                                        deleting = false
                                    }
                                }
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = COUIIcons.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = colors.labelPrimary,
                    )
                }
            }
            CouiCircleAction(
                icon = COUIIcons.Ok,
                contentDescription = stringResource(R.string.save),
                enabled = loaded && !saving && !deleting,
                container = true,
                onClick = { save() },
            )
        },
        overlays = {
            val msg = error
            if (msg != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.grp_edit_group),
                    summary = msg,
                    confirmText = okLabel,
                    cancelText = cancelLabel,
                    onConfirm = { error = null },
                    onDismiss = { error = null },
                )
            }
            if (discardAsk) {
                UnsavedChangesDialog(
                    onSave = {
                        discardAsk = false
                        if (loaded && !saving && !deleting) save()
                    },
                    onDiscard = {
                        discardAsk = false
                        if (!saving && !deleting) {
                            DataStore.dirty = false
                            onBack()
                        }
                    },
                    onCancel = { discardAsk = false },
                )
            }
            val text = textRow
            if (text != null) {
                val key = text.key.orEmpty()
                CouiTextInputDialog(
                    title = text.title,
                    initial = store.getString(key, null) ?: text.defaultValue ?: "",
                    summary = text.dialogMessage ?: text.summary,
                    onDismiss = { textRow = null },
                    onSave = { value ->
                        writeString(key, value)
                        textRow = null
                    },
                )
            }
            val summary = deleteSummary
            if (summary != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.confirm_remove_group),
                    summary = summary,
                    confirmText = stringResource(R.string.delete),
                    cancelText = cancelLabel,
                    destructive = true,
                    onConfirm = {
                        deleteSummary = null
                        if (editingId > 0 && !deleting && !saving && !disposed.get()) {
                            deleting = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        GroupRepo.delete(editingId)
                                        SubscriptionScheduler.schedule()
                                    }
                                    if (!disposed.get()) {
                                        DataStore.dirty = false
                                        deleting = false
                                        onBack()
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    if (!disposed.get()) {
                                        error = e.message ?: e.toString()
                                        deleting = false
                                    }
                                }
                            }
                        }
                    },
                    onDismiss = { if (!deleting) deleteSummary = null },
                )
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
            return@CouiPage
        }

        fun sectionRows(prefix: String, section: SettingSection?) {
            if (section == null) return
            if (section.title != null) item(key = "cat-$prefix") { PreferenceCategory(title = section.title) }
            item(key = "card-$prefix") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        section.rows.forEachIndexed { index, row ->
                            // The Advanced toggle row is the expandable group's header below, not a card row.
                            if (row.key == KEY_ADVANCED_TOGGLE) return@forEachIndexed
                            item(key = "row-$prefix-${row.key ?: index}") { GroupRow(row, rowContext) }
                        }
                    }
                }
            }
        }

        val common = sections.firstOrNull { it.title == commonTitle } ?: sections.firstOrNull()
        val subscriptionSection = sections.firstOrNull { it.title == subscriptionTitle }
        val filterSection = sections.firstOrNull { it.title == filterTitle }
        val advancedSections = sections.filter { it.title in advancedTitles }
        val known = setOf(commonTitle, subscriptionTitle, filterTitle) + advancedTitles

        sectionRows("common", common)
        if (subscription) {
            sectionRows("subscription", subscriptionSection)
            // The request / update options fold into the official expandable group.
            expandableGroup(
                key = "group-advanced",
                title = advancedTitle,
                summary = advancedSummary,
                expanded = advanced,
                onExpandedChange = { advanced = it },
            ) {
                advancedSections.forEachIndexed { i, section ->
                    if (section.title != null) {
                        PreferenceCategory(title = section.title)
                    }
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            section.rows.forEachIndexed { index, row ->
                                item(key = "advrow-$i-${row.key ?: index}") { GroupRow(row, rowContext) }
                            }
                        }
                    }
                }
            }
            sectionRows("filter", filterSection)
        }
        // Safety net: anything the titles above did not match is still shown, never lost.
        sections.filter { it.title !in known }.forEachIndexed { i, section -> sectionRows("other-$i", section) }
    }
}

/**
 * One row of the group editor: the View editor's special rows (front/landing pickers, routing, the Advanced toggle,
 * the dynamic override menus, the protocol multi-select) and everything else through [StoreSettingRow].
 */
@Composable
private fun GroupRow(row: SettingRow, ctx: GroupRowContext) {
    val key = row.key ?: return
    val enabled = ctx.enabled(row)
    when (key) {
        KEY_FRONT, KEY_LANDING -> {
            val id = remember(ctx.revision, key) { proxyId(ctx.store, key) }
            // The official full-page single-choice list: a subscription can hold hundreds of nodes,
            // the wrong surface for a small popup dialog. Auto selectors cannot hold a fixed slot.
            // A stored id no longer in the list selects nothing (the summary says "missing profile").
            val entries = remember(ctx.proxyChoices, ctx.noneLabel) {
                listOf(ListPreferenceEntry(ctx.noneLabel)) +
                    ctx.proxyChoices.map { ListPreferenceEntry(it.label, enabled = !it.autoSelector) }
            }
            val selectedIndex = if (id <= 0) 0 else ctx.proxyChoices.indexOfFirst { it.id == id } + 1
            ActivityDialogPreference(
                entries = entries,
                selectedIndex = selectedIndex,
                onSelectedIndexChange = { i -> ctx.onProxyPicked(key, i) },
                title = row.title,
                dialogTitle = row.title,
                summary = if (id <= 0) {
                    ctx.noneLabel
                } else {
                    ctx.proxyLabels[id] ?: ctx.context.getString(R.string.grp_missing_profile, id)
                },
                showValue = false,
                enabled = enabled,
            )
        }
        KEY_ROUTE -> {
            val current = remember(ctx.revision) { ctx.store.getString(KEY_ROUTE, null) ?: "-1" }
            val labels = ctx.routeChoices.map { it.second }
            val index = ctx.routeChoices.indexOfFirst { it.first == current }
            if (labels.isEmpty()) {
                BasicComponent(title = row.title, summary = current, enabled = enabled)
            } else {
                val items = if (index >= 0) labels else labels + current
                OverlayDropdownPreference(
                    items = items,
                    selectedIndex = if (index >= 0) index else items.lastIndex,
                    title = row.title,
                    summary = ctx.routeTip,
                    enabled = enabled,
                    onSelectedIndexChange = { i ->
                        ctx.routeChoices.getOrNull(i)?.let { ctx.onMenuValue(KEY_ROUTE, it.first) }
                    },
                )
            }
        }
        KEY_ADVANCED_TOGGLE -> { /* the expandable group's header owns this row */ }
        KEY_TYPE_EXCLUDE -> {
            val chosen = remember(ctx.revision) {
                ctx.store.getStringSet(KEY_TYPE_EXCLUDE, null) ?: emptySet()
            }
            val selected = ctx.typeExcludeIds.indices.filter { ctx.typeExcludeIds[it] in chosen }.toSet()
            val summary = ctx.typeExcludeIds.indices
                .filter { it in selected }
                .joinToString(", ") { ctx.typeExcludeLabels[it] }
            MultiSelectListPreference(
                entries = remember(ctx.revision) {
                    ctx.typeExcludeLabels.map { ListPreferenceEntry(text = it) }
                },
                selectedIndices = selected,
                onSelectedIndicesChange = { set ->
                    ctx.onStringSet(
                        KEY_TYPE_EXCLUDE,
                        ctx.typeExcludeIds.filterIndexed { i, _ -> i in set }.toSet(),
                    )
                },
                title = row.title,
                summary = summary.ifEmpty { ctx.excludeEmpty } + "\n" + ctx.typeExcludeTip,
                confirmButtonText = ctx.okLabel,
                cancelButtonText = ctx.cancelLabel,
                enabled = enabled,
            )
        }
        else -> {
            val effective = effectiveRow(row, ctx)
            val menuKey = effective.key
            if (effective.kind == SettingRow.Kind.MENU) {
                val labels = effective.entries.ifEmpty { effective.entryValues }
                val values = effective.entryValues.ifEmpty { effective.entries }
                val current = remember(ctx.revision, menuKey) {
                    menuKey?.let { ctx.store.getString(it, null) } ?: effective.defaultValue ?: ""
                }
                if (menuKey == null || labels.isEmpty()) {
                    BasicComponent(
                        title = effective.title,
                        summary = ctx.summaries[key] ?: current,
                        enabled = enabled,
                    )
                } else {
                    val index = values.indexOf(current)
                    val items = if (index >= 0) labels else labels + current
                    OverlayDropdownPreference(
                        items = items,
                        selectedIndex = if (index >= 0) index else items.lastIndex,
                        title = effective.title,
                        enabled = enabled,
                        onSelectedIndexChange = { i ->
                            values.getOrNull(i)?.let { value -> ctx.onMenuValue(menuKey, value) }
                        },
                    )
                }
            } else {
                StoreSettingRow(
                    row = effective,
                    store = ctx.store,
                    revision = ctx.revision.toLong(),
                    enabled = enabled,
                    summaryOverride = ctx.summaries[key],
                    onClick = { ctx.onText(effective) },
                    onCheckedChange = { value -> ctx.onSwitch(key, value) },
                )
            }
        }
    }
}

/** The row as the editor shows it: dynamic menu entries, and the URL row rendered as a text row. */
private fun effectiveRow(row: SettingRow, ctx: GroupRowContext): SettingRow {
    val key = row.key ?: return row
    ctx.menuEntries[key]?.let { (entries, values) -> return row.copy(entries = entries, entryValues = values) }
    if (key == "subscriptionLink") return row.copy(kind = SettingRow.Kind.TEXT)
    return row
}

// ------------------------------------------------------------------------------------------------ load / save

/** DialogEditGroup's writeToCache: the group's stored fields into the cache store, with the View encodings. */
private fun writeToCache(store: PreferenceDataStore, group: ProxyGroup, initialRoute: String) {
    DataStore.groupName = group.name
    DataStore.groupType = if (group.isSubscription) TYPE_SUBSCRIPTION else TYPE_BASIC
    DataStore.subscriptionLink = group.url
    store.putString(KEY_FRONT, group.frontProxyId.coerceAtLeast(-1L).toString())
    store.putString(KEY_LANDING, group.landingProxyId.coerceAtLeast(-1L).toString())
    store.putBoolean(KEY_AUTO_CLEAR, group.autoClearUnavailable)
    store.putString(KEY_ROUTE, initialRoute)
    store.putBoolean(KEY_SKIP_AUTO_UPDATE, group.skipAutoUpdate)
    store.putBoolean(KEY_IMPORT_ROUTE, group.importSubRoute)
    store.putBoolean(KEY_HIDE_CARD, group.subOptions.hideCard)
    val options = group.subOptions
    store.putString(KEY_USER_AGENT, options.userAgent)
    store.putString(KEY_TLS_VERSION, overrideIndex(options.tlsVersion?.value))
    store.putString(KEY_HTTP_VERSION, overrideIndex(options.httpVersion?.value))
    store.putString(KEY_UPDATE_INTERVAL, options.updateInterval.takeIf { it > 0 }?.toString().orEmpty())
    store.putString(
        KEY_SERVER_INTERVAL,
        when (options.respectServerInterval) {
            null -> "0"
            true -> "1"
            false -> "2"
        },
    )
    store.putString(KEY_SEND_HWID, options.sendHwid.value.toString())
    store.putString(KEY_HWID, options.hwid)
    store.putString(KEY_HWID_OS, options.hwidOs)
    store.putString(KEY_HWID_OS_VERSION, options.hwidOsVersion)
    store.putString(KEY_HWID_MODEL, options.hwidModel)
    store.putBoolean(KEY_KEEP_WORKING, options.keepWorking)
    store.putBoolean(KEY_REMOVE_DUPLICATES, options.removeDuplicates)
    store.putBoolean(KEY_REMOVE_INSECURE, options.removeInsecure)
    store.putBoolean(KEY_REMOVE_INVALID, options.removeInvalid)
    store.putBoolean(KEY_URL_TEST, options.urlTest)
    store.putBoolean(KEY_REMOVE_UNAVAILABLE, options.removeUnavailable)
    store.putBoolean(KEY_SORT_BY_LATENCY, options.sortByLatency)
    store.putString(KEY_NAME_FILTER, options.nameFilter)
    store.putString(KEY_NAME_EXCLUDE, options.nameExclude)
    store.putStringSet(KEY_TYPE_EXCLUDE, options.typeExclude.toMutableSet())
    store.putString(KEY_COUNTRY_FILTER, options.countryFilter)
}

/** overrideIndex: index 0 keeps the default, the enum values follow. */
private fun overrideIndex(value: Int?): String = (if (value == null) 0 else value + 1).toString()

/**
 * DialogEditGroupAdvanced::accept: the strings trimmed, disabled fields kept, the interval as entered; the ticked
 * types in the desktop's order, then the unknown ones; the country rules normalized.
 */
private fun optionsFromCache(store: PreferenceDataStore, unknownTypes: List<String>): SubscriptionOptions {
    fun text(key: String) = store.getString(key, null).orEmpty().trim()
    fun flag(key: String) = store.getBoolean(key, false)
    fun overrideAt(key: String): Int? = store.getString(key, null)?.toIntOrNull()?.takeIf { it > 0 }?.minus(1)
    val minutes = text(KEY_UPDATE_INTERVAL).toIntOrNull() ?: 0
    val ticked = store.getStringSet(KEY_TYPE_EXCLUDE, null) ?: emptySet()
    val countryText = text(KEY_COUNTRY_FILTER)
    // Only normalize when every code is valid; invalid text is kept as entered (the save gate flags it).
    val countryFilter = if (CountryRules.problems(countryText).isEmpty()) CountryRules.normalize(countryText) else countryText
    return SubscriptionOptions(
        userAgent = text(KEY_USER_AGENT),
        tlsVersion = overrideAt(KEY_TLS_VERSION)?.let(SubTlsVersion::of),
        httpVersion = overrideAt(KEY_HTTP_VERSION)?.let(SubHttpVersion::of),
        sendHwid = SendHwid.of(
            store.getString(KEY_SEND_HWID, null)?.toIntOrNull() ?: SendHwid.KEEP_DEFAULT.value,
        ),
        hwid = text(KEY_HWID),
        hwidOs = text(KEY_HWID_OS),
        hwidOsVersion = text(KEY_HWID_OS_VERSION),
        hwidModel = text(KEY_HWID_MODEL),
        updateInterval = if (minutes > 0) minutes else 0,
        respectServerInterval = overrideAt(KEY_SERVER_INTERVAL)?.let { it == 0 },
        keepWorking = flag(KEY_KEEP_WORKING),
        removeDuplicates = flag(KEY_REMOVE_DUPLICATES),
        removeInsecure = flag(KEY_REMOVE_INSECURE),
        removeInvalid = flag(KEY_REMOVE_INVALID),
        urlTest = flag(KEY_URL_TEST),
        removeUnavailable = flag(KEY_REMOVE_UNAVAILABLE),
        sortByLatency = flag(KEY_SORT_BY_LATENCY),
        nameFilter = text(KEY_NAME_FILTER),
        nameExclude = text(KEY_NAME_EXCLUDE),
        typeExclude = (SubscriptionNameFilter.PROTOCOLS.map { it.id } + unknownTypes).filter { it in ticked },
        countryFilter = countryFilter,
        hideCard = flag(KEY_HIDE_CARD),
    )
}

private fun proxyId(store: PreferenceDataStore, key: String): Long =
    store.getString(key, null)?.toLongOrNull()?.takeIf { it > 0 } ?: -1L

/** get_proxy_name: "[group] name"; null when the profile or its group is gone. */
private fun proxyLabel(id: Long): String? {
    val profile = ProfileManager.getProfile(id) ?: return null
    val group = GroupRepo.get(profile.groupId) ?: return null
    return "[" + group.displayName() + "] " + profile.displayName()
}

/** The off-main-thread snapshot [GroupEditPage] applies once its load finishes. */
private class LoadedGroup(
    val routeChoices: List<Pair<String, String>>,
    val initialRoute: String,
    val unknownTypes: List<String>,
    val loadedFront: Long,
    val loadedLanding: Long,
    val proxyLabels: Map<Long, String>,
    val proxyChoices: List<ProfileChoice>,
    val groupCount: Int,
    val defaults: GroupDefaults,
)

private sealed interface GroupSaveOutcome {
    data class Error(val message: String) : GroupSaveOutcome
    data object Missing : GroupSaveOutcome
    data class Saved(val refreshNeeded: Boolean, val restartNeeded: Boolean) : GroupSaveOutcome
}

/**
 * GroupSettingsActivity's save gate checks: subscription URL (content:// or a valid http(s) URL), name filters,
 * country rules, update interval, and the header rules for the User-Agent and the HWID fields that are actually sent.
 */
private fun validateGroupSettings(
    context: Context,
    store: PreferenceDataStore,
    subscription: Boolean,
    globalSendHwid: Boolean,
): String? {
    if (!subscription) return null
    val errors = ArrayList<String>()
    fun add(label: Int, message: String) {
        if (message.isNotEmpty()) {
            errors.add(context.getString(R.string.validation_route_issue, context.getString(label), message))
        }
    }
    val url = DataStore.subscriptionLink.trim()
    if (!url.startsWith("content://", ignoreCase = true)) {
        add(R.string.grp_url, Validation.url(url, SettingChecks.HTTP, Empty.Required))
    }
    for ((key, label) in listOf(KEY_NAME_FILTER to R.string.grp_filter_include, KEY_NAME_EXCLUDE to R.string.grp_filter_exclude)) {
        val pattern = store.getString(key, null).orEmpty()
        SubscriptionNameFilter.error(pattern)?.let { add(label, context.getString(R.string.validation_regex, it)) }
    }
    val country = store.getString(KEY_COUNTRY_FILTER, null).orEmpty()
    val badCodes = CountryRules.problems(country)
    if (badCodes.isNotEmpty()) {
        add(
            R.string.grp_filter_countries,
            context.getString(R.string.validation_country_rules, badCodes.joinToString(", ")),
        )
    }
    add(R.string.grp_update_interval, SettingChecks.groupUpdateInterval(store.getString(KEY_UPDATE_INTERVAL, null).orEmpty()))
    add(R.string.grp_user_agent, SettingChecks.headerValue(store.getString(KEY_USER_AGENT, null).orEmpty().trim()))
    val mode = SendHwid.of(store.getString(KEY_SEND_HWID, null)?.toIntOrNull() ?: SendHwid.KEEP_DEFAULT.value)
    val hwidSent = mode == SendHwid.ON || (mode == SendHwid.KEEP_DEFAULT && globalSendHwid)
    if (hwidSent) {
        add(R.string.grp_hwid, SettingChecks.headerValue(store.getString(KEY_HWID, null).orEmpty().trim()))
        add(R.string.grp_os, SettingChecks.headerValue(store.getString(KEY_HWID_OS, null).orEmpty().trim()))
        add(R.string.grp_os_version, SettingChecks.headerValue(store.getString(KEY_HWID_OS_VERSION, null).orEmpty().trim()))
        add(R.string.grp_device_model, SettingChecks.headerValue(store.getString(KEY_HWID_MODEL, null).orEmpty().trim()))
    }
    return errors.takeIf { it.isNotEmpty() }?.joinToString("\n")
}
