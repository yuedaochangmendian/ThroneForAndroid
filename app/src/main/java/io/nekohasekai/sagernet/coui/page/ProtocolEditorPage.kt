package io.nekohasekai.sagernet.coui.page

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.ExpandLess
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.pinProfileShortcut
import io.nekohasekai.sagernet.coui.state.PROFILE_RAW_JSON_KEY
import io.nekohasekai.sagernet.coui.state.ProtocolBindings
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingsXml
import io.nekohasekai.sagernet.coui.ui.ChainStepTestDialog
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiOverlayDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.CouiTextInputDialog
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.UnsavedChangesDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.matsuri.proxy.PreferenceBindingManager
import io.nekohasekai.sagernet.outbound.common.MUX_CUSTOM
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.types.Shadowsocks
import io.nekohasekai.sagernet.outbound.types.shadowsocksPluginName
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.json.ProfileJson
import io.nekohasekai.sagernet.validation.Issue
import io.nekohasekai.sagernet.validation.Severity
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The dialogs the editor's actions open, one at a time. */
private enum class EditorMenu { Actions, Delete, Move, Discard }

/** What the protocol editor loads off the main thread before it draws its rows. */
private class ProtocolLoaded(
    val entity: ProxyEntity?,
    val outbound: Outbound,
    val rawText: String,
    val dirty: Boolean,
    val pendingFailedText: String?,
    val groupId: Long,
)

private sealed interface ProtocolLoadOutcome {
    data object Missing : ProtocolLoadOutcome
    class Failed(val message: String) : ProtocolLoadOutcome
    class Ready(val data: ProtocolLoaded) : ProtocolLoadOutcome
}

private sealed interface ProtocolSaveOutcome {
    class Error(val message: String) : ProtocolSaveOutcome
    class Warnings(val messages: List<String>) : ProtocolSaveOutcome
    data object Missing : ProtocolSaveOutcome
    data object Saved : ProtocolSaveOutcome
}

private class HopOption(val id: Long, val name: String, val type: String)

/**
 * The Compose + COUI protocol editor: rows parsed from the protocol's preference XML, values held in the
 * profile cache store through the same [PreferenceBindingManager] the View editor used, saved through
 * ProfileManager. Validation runs the outbound's own Validate before save.
 *
 * The actions are ProfileSettingsActivity's menu: remove (with its hop warning), move to another group, pin a
 * launcher shortcut and edit the whole ExportToJson in [JsonEditPage]; back asks before dropping edits.
 */
@Composable
fun ProtocolEditorPage(
    profileId: Long,
    type: String,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onEditJson: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var entity by remember { mutableStateOf<ProxyEntity?>(null) }
    var outbound by remember { mutableStateOf<Outbound?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var invalidProfile by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<EditorMenu?>(null) }
    var textRow by remember { mutableStateOf<SettingRow?>(null) }
    var jsonRow by remember { mutableStateOf<SettingRow?>(null) }
    var chainEditor by remember { mutableStateOf(false) }
    var chainTestIds by remember { mutableStateOf<List<Long>?>(null) }
    var chainSummary by remember { mutableStateOf("") }
    var editingGroupId by remember { mutableLongStateOf(0L) }
    var rawJsonSynced by remember { mutableStateOf("") }
    // A pending raw JSON text that failed to parse: kept so reopening the JSON editor shows the user's text again.
    var pendingRawText by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var openingJson by remember { mutableStateOf(false) }
    var applyingRaw by remember { mutableStateOf(false) }
    var runningProfileId by remember { mutableLongStateOf(0L) }
    var hopWarning by remember { mutableStateOf("") }
    var moveGroups by remember { mutableStateOf<List<ProxyGroup>>(emptyList()) }
    val snackbar = remember { SnackbarHostState() }
    val disposed = remember { AtomicBoolean(false) }
    val pbm = remember(type) { PreferenceBindingManager().also { ProtocolBindings.bind(type, it) } }
    val sections = remember(type) { SettingsXml.parse(context, ProtocolBindings.xmlRes(type)) }
    val dataVersion = rememberDataVersion()
    val invalidJson = stringResource(R.string.raw_json_invalid)

    DisposableEffect(Unit) { onDispose { disposed.set(true) } }

    LaunchedEffect(dataVersion) {
        runningProfileId = withContext(Dispatchers.IO) {
            runCatching { ProfileManager.runningProfileId() }.getOrDefault(0L)
        }
    }
    LaunchedEffect(profileId, dataVersion) {
        hopWarning = withContext(Dispatchers.IO) {
            runCatching { if (profileId > 0) GroupRepo.hopWarning(listOf(profileId)) else "" }.getOrDefault("")
        }
    }
    LaunchedEffect(dataVersion, editingGroupId) {
        moveGroups = withContext(Dispatchers.IO) {
            runCatching { GroupRepo.all().filter { !it.archive && it.id != DataStore.editingGroup } }
                .getOrDefault(emptyList())
        }
    }

    /** The View editor's `init()`: the outbound into the cache, plus the rows no binding expresses. Call off the main thread. */
    fun cacheOutbound(ob: Outbound) {
        pbm.writeToCacheAll(ob)
        ProtocolBindings.writeUnbound(type, ob)
        if (type == "shadowsocks") {
            DataStore.profileCacheStore.putString(
                "plugin",
                shadowsocksPluginName((ob as Shadowsocks).plugin),
            )
        }
    }

    /** The JSON edited in [JsonEditPage] replaces the outbound and the rows reload from it. */
    suspend fun applyRawJson(text: String, dirty: Boolean = true) {
        // The text already synced (the JSON editor was opened on this outbound and cancelled): only restore dirty state.
        if (text == rawJsonSynced) {
            try {
                withContext(Dispatchers.IO) { DataStore.dirty = dirty }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
            }
            return
        }
        val fresh = ProtocolBindings.create(type)
        val parsed = try {
            withContext(Dispatchers.IO) {
                val obj = JsonInput.parseObjectOrNull(text)
                if (fresh == null || obj == null || obj.isEmpty()) {
                    false
                } else {
                    try {
                        fresh.parseFromJson(obj)
                    } catch (e: Exception) {
                        Logs.w(e)
                        false
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            false
        }
        if (!parsed || fresh == null) {
            // Keep the rejected text in the handoff key and as the pending text so it is not silently dropped.
            try {
                withContext(Dispatchers.IO) {
                    DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
            }
            if (!disposed.get()) {
                rawJsonSynced = text
                pendingRawText = text
                error = invalidJson
            }
            return
        }
        try {
            withContext(Dispatchers.IO) {
                cacheOutbound(fresh)
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
                DataStore.dirty = dirty
            }
            if (disposed.get()) return
            rawJsonSynced = text
            pendingRawText = null
            outbound = fresh
            if (error == invalidJson) error = null
            revision++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) error = e.message ?: e.toString()
        }
    }

    /**
     * ProfileSettingsActivity.openRawJsonEditor: the pending edits go through the JSON, not just the stored profile.
     * The page is off screen while [JsonEditPage] is open (the navigation disposes it), so the result comes back
     * through [JsonEditResult] rather than a launcher.
     */
    fun openRawJsonEditor() {
        if (disposed.get() || openingJson || saving || busy || applyingRaw) return
        openingJson = true
        val ob = outbound
        val storedRaw = entity?.outboundJson
        val preserved = pendingRawText
        val dirty = DataStore.dirty
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val shown = when {
                        preserved != null -> preserved
                        ob != null && !ob.invalid -> {
                            // Apply the cache's pending edits to a fresh outbound, never mutating the live
                            // composition state off the main thread.
                            val fresh = ProtocolBindings.create(type)
                            if (fresh != null) {
                                pbm.fromCacheAll(fresh)
                                ProtocolBindings.readUnbound(type, fresh)
                                ProfileJson.text(fresh)
                            } else {
                                ProfileJson.text(ob)
                            }
                        }
                        else -> storedRaw.orEmpty().ifBlank { "{}" }
                    }
                    DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, shown)
                    shown
                }
                if (disposed.get()) {
                    openingJson = false
                    return@launch
                }
                openingJson = false
                rawJsonSynced = text
                // pendingRawText stays until a new text parses: cancelling the JSON editor leaves the rejected text flagged.
                onEditJson(dirty)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) {
                    openingJson = false
                    error = e.message ?: e.toString()
                }
            }
        }
    }

    /** ProfilesRepo's MoveToGroup: refused while either group's subscription rewrites it. */
    fun moveTo(target: ProxyGroup) {
        if (saving || busy || applyingRaw || disposed.get()) return
        busy = true
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    ProfileManager.moveToGroup(listOf(profileId), target.id, SubscriptionClient.states.value.keys)
                }
                if (disposed.get()) {
                    busy = false
                    return@launch
                }
                val refusal = outcome.refusal
                if (refusal != null) {
                    snackbar.showSnackbar(SubscriptionClient.refusalText(refusal))
                    busy = false
                } else {
                    DataStore.editingGroup = target.id
                    busy = false
                    onBack()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) {
                    error = e.message ?: e.toString()
                    busy = false
                }
            }
        }
    }

    /** The save gate: field errors keep the editor open; warnings ask before saving. */
    fun save(confirmed: Boolean = false) {
        val ob = outbound ?: return
        // An InvalidOutbound has no fields to read back: nothing this editor could save.
        if (ob.invalid) return
        if (saving || busy || applyingRaw || disposed.get()) return
        saving = true
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    pbm.fromCacheAll(ob)
                    ProtocolBindings.readUnbound(type, ob)
                    val formError = ProtocolBindings.validationError(type, ob)
                    if (formError != null) return@withContext ProtocolSaveOutcome.Error(formError)
                    val issues = ArrayList<Issue>()
                    ob.validate(issues, SettingsMapper.buildContext())
                    val firstError = issues.firstOrNull { it.severity == Severity.Error }
                    if (firstError != null) return@withContext ProtocolSaveOutcome.Error(firstError.message)
                    if (!confirmed) {
                        val messages = (ProtocolBindings.validationWarnings(type, ob) +
                            issues.filter { it.severity == Severity.Warning }.map { it.message })
                            .filter { it.isNotEmpty() }
                            .distinct()
                        if (messages.isNotEmpty()) return@withContext ProtocolSaveOutcome.Warnings(messages)
                    }
                    if (profileId == 0L) {
                        val created = ProfileManager.createProfile(DataStore.editingGroup, ob)
                        ProfileManager.postUpdate(created.id)
                    } else {
                        val e = entity ?: return@withContext ProtocolSaveOutcome.Missing
                        // The stored test results describe the old server (DialogEditProfile::accept).
                        val stored = ProxyEntity.parseOutbound(e.type, e.outboundJson)
                        if (stored.getAddress() != ob.getAddress() || stored.getPort() != ob.getPort()) {
                            ProfileManager.clearTestResults(listOf(e.id))
                        }
                        ProfileManager.updateOutbound(e.putOutbound(ob))
                    }
                    ProtocolSaveOutcome.Saved
                }
                if (disposed.get()) {
                    saving = false
                    return@launch
                }
                when (outcome) {
                    is ProtocolSaveOutcome.Error -> {
                        error = outcome.message
                        saving = false
                    }
                    is ProtocolSaveOutcome.Warnings -> {
                        warnings = outcome.messages
                        saving = false
                    }
                    ProtocolSaveOutcome.Missing -> {
                        error = context.getString(R.string.grp_missing_profile, profileId)
                        saving = false
                    }
                    ProtocolSaveOutcome.Saved -> {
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
                    error = e.message ?: e.toString()
                    saving = false
                }
            }
        }
    }

    val requestBack: () -> Unit = {
        if (!saving && !busy && !openingJson && !applyingRaw) {
            if (DataStore.dirty) menu = EditorMenu.Discard else onBack()
        }
    }
    BackHandler(enabled = loaded) { requestBack() }

    LaunchedEffect(profileId, type) {
        // Taken before the page is drawn: the JSON editor that opened this page saved here (it is disposed with
        // this one by the navigation, so its result cannot be a callback).
        val pending = JsonEditResult.take(profileId)
        try {
            val outcome = withContext(Dispatchers.IO) {
                val e = if (profileId > 0) ProfileManager.getProfile(profileId) else null
                if (profileId > 0 && e == null) return@withContext ProtocolLoadOutcome.Missing
                DataStore.editingId = profileId
                val resolvedGroupId = e?.groupId ?: GroupRepo.currentId()
                DataStore.editingGroup = resolvedGroupId
                val base = e?.outbound ?: ProtocolBindings.create(type)
                    ?: return@withContext ProtocolLoadOutcome.Failed(
                        context.getString(R.string.validation_import_unsupported_type, type),
                    )
                var chosen = base
                var pendingFailed: String? = null
                val rawText: String
                if (pending != null) {
                    val fresh = ProtocolBindings.create(type)
                    val obj = JsonInput.parseObjectOrNull(pending.text)
                    val ok = fresh != null && obj != null && obj.isNotEmpty() && try {
                        fresh.parseFromJson(obj)
                    } catch (ex: Exception) {
                        Logs.w(ex)
                        false
                    }
                    if (ok && fresh != null) {
                        chosen = fresh
                        rawText = pending.text
                    } else {
                        // Never fall back to the stored outbound silently: keep the rejected text for a retry.
                        pendingFailed = pending.text
                        rawText = if (base.invalid) {
                            e?.outboundJson.orEmpty().ifBlank { "{}" }
                        } else {
                            ProfileJson.text(base)
                        }
                    }
                } else {
                    rawText = if (base.invalid) {
                        e?.outboundJson.orEmpty().ifBlank { "{}" }
                    } else {
                        ProfileJson.text(base)
                    }
                }
                if (!chosen.invalid) {
                    pbm.writeToCacheAll(chosen)
                    ProtocolBindings.writeUnbound(type, chosen)
                    if (type == "shadowsocks") {
                        DataStore.profileCacheStore.putString(
                            "plugin",
                            shadowsocksPluginName((chosen as Shadowsocks).plugin),
                        )
                    }
                    DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, rawText)
                    DataStore.dirty = pending?.dirty == true
                }
                ProtocolLoadOutcome.Ready(
                    ProtocolLoaded(e, chosen, rawText, pending?.dirty == true, pendingFailed, resolvedGroupId),
                )
            }
            if (disposed.get()) return@LaunchedEffect
            when (outcome) {
                ProtocolLoadOutcome.Missing -> {
                    onBack()
                    return@LaunchedEffect
                }
                is ProtocolLoadOutcome.Failed -> {
                    error = outcome.message
                    return@LaunchedEffect
                }
                is ProtocolLoadOutcome.Ready -> {
                    val data = outcome.data
                    entity = data.entity
                    outbound = data.outbound
                    editingGroupId = data.groupId
                    if (data.outbound.invalid) {
                        // Unparsable stored JSON: there are no rows to edit and no outbound any action could save.
                        // The JSON editor is the way out, offered by the dialog below.
                        pendingRawText = data.pendingFailedText
                        rawJsonSynced = ""
                        invalidProfile = true
                        loaded = false
                    } else {
                        rawJsonSynced = data.rawText
                        invalidProfile = false
                        if (data.pendingFailedText != null) {
                            pendingRawText = data.pendingFailedText
                            error = invalidJson
                        } else {
                            pendingRawText = null
                        }
                        loaded = true
                        revision++
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) error = e.message ?: e.toString()
        }
    }

    // A page that stayed composed (no disposal) follows the JSON editor's saves instead of reloading.
    val jsonEditRevision by JsonEditResult.revision.collectAsStateWithLifecycle()
    LaunchedEffect(jsonEditRevision, loaded) {
        if (!loaded) return@LaunchedEffect
        val result = JsonEditResult.take(profileId) ?: return@LaunchedEffect
        applyingRaw = true
        try {
            applyRawJson(result.text, result.dirty)
        } finally {
            if (!disposed.get()) applyingRaw = false
        }
    }

    // Names of the chain's hops for the row summary, resolved off the main thread.
    LaunchedEffect(loaded, revision, type) {
        if (!loaded || type != "chain") return@LaunchedEffect
        try {
            chainSummary = withContext(Dispatchers.IO) {
                val raw = DataStore.profileCacheStore.getString("chainProxyIds").orEmpty()
                val tokens = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (tokens.isEmpty()) return@withContext ""
                val numeric = tokens.mapNotNull { it.toLongOrNull() }
                val profiles = if (numeric.isEmpty()) emptyMap() else
                    ProfileManager.getProfiles(numeric).associateBy { it.id }
                tokens.joinToString(", ") { token ->
                    val id = token.toLongOrNull()
                    val profile = if (id != null) profiles[id] else null
                    profile?.displayName()
                        ?: if (id != null) context.getString(R.string.grp_missing_profile, id) else token
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
        }
    }

    val obSnapshot = outbound
    val visibilityRevision = revision

    CouiPage(
        title = stringResource(R.string.profile_config),
        subtitle = if (profileId > 0) entity?.displayName().orEmpty() else type,
        modifier = modifier,
        onBack = requestBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
        actions = {
            val colors = COUITheme.colorScheme
            // Nothing here can act on an outbound that is not loaded (or is an InvalidOutbound).
            val ready = loaded && outbound?.invalid != true
            val idle = ready && !saving && !busy && !openingJson && !applyingRaw
            val canDelete = profileId > 0 && idle && runningProfileId != profileId
            if (canDelete) {
                IconButton(
                    onClick = { if (idle) menu = EditorMenu.Delete },
                    enabled = idle,
                ) {
                    Icon(
                        imageVector = COUIIcons.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = colors.labelPrimary,
                    )
                }
            }
            IconButton(
                onClick = { if (idle) menu = EditorMenu.Actions },
                enabled = idle,
            ) {
                Icon(
                    imageVector = COUIIcons.More,
                    contentDescription = stringResource(R.string.coui_more),
                    tint = colors.labelPrimary,
                )
            }
            CouiCircleAction(
                icon = COUIIcons.Ok,
                contentDescription = stringResource(R.string.save),
                enabled = idle,
                container = true,
                onClick = { save() },
            )
        },
        overlays = {
            val msg = error
            if (msg != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.profile_config),
                    summary = msg,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = { error = null },
                    onDismiss = { error = null },
                )
            }
            if (warnings.isNotEmpty()) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.channel_warnings),
                    summary = warnings.joinToString("\n"),
                    confirmText = stringResource(R.string.save),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = {
                        warnings = emptyList()
                        save(confirmed = true)
                    },
                    onDismiss = { warnings = emptyList() },
                )
            }
            if (invalidProfile) {
                // The stored JSON does not parse into this type: the JSON editor is the only way to fix it.
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.profile_config),
                    summary = invalidJson,
                    confirmText = stringResource(R.string.edit_as_json),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = {
                        invalidProfile = false
                        openRawJsonEditor()
                    },
                    onDismiss = { invalidProfile = false },
                )
            }
            when (menu) {
                EditorMenu.Actions -> {
                    val entries = ArrayList<Pair<String, () -> Unit>>()
                    // Like the list: the started profile can be edited, not deleted.
                    if (profileId == 0L || runningProfileId != profileId) {
                        entries += stringResource(R.string.delete) to {
                            if (profileId == 0L) {
                                // Nothing stored yet: closing the editor is the whole delete.
                                DataStore.dirty = false
                                onBack()
                            } else {
                                menu = EditorMenu.Delete
                            }
                        }
                    }
                    if (profileId > 0) {
                        entries += stringResource(R.string.move) to { menu = EditorMenu.Move }
                    }
                    if (profileId > 0) {
                        entries += stringResource(R.string.create_shortcut) to {
                            val ent = entity
                            if (ent != null) pinProfileShortcut(context, ent.id, ent.displayName())
                        }
                    }
                    entries += stringResource(R.string.edit_as_json) to { openRawJsonEditor() }
                    CouiChoiceDialog(
                        show = true,
                        title = entity?.displayName() ?: stringResource(R.string.profile_config),
                        items = entries.map { it.first },
                        onPick = { i ->
                            menu = null
                            if (!saving && !busy && !openingJson && !applyingRaw) entries.getOrNull(i)?.second?.invoke()
                        },
                        onDismiss = { menu = null },
                    )
                }
                EditorMenu.Delete -> {
                    val name = entity?.displayName().orEmpty()
                    CouiConfirmDialog(
                        show = true,
                        title = pluralStringResource(R.plurals.confirm_remove_profiles, 1, 1),
                        summary = name + hopWarning,
                        confirmText = stringResource(R.string.delete),
                        cancelText = stringResource(android.R.string.cancel),
                        destructive = true,
                        onConfirm = {
                            menu = null
                            if (!saving && !busy && !disposed.get()) {
                                val ent = entity
                                if (ent == null) {
                                    if (profileId > 0) {
                                        error = context.getString(R.string.grp_missing_profile, profileId)
                                    } else {
                                        DataStore.dirty = false
                                        onBack()
                                    }
                                } else {
                                    busy = true
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                ProfileManager.deleteProfile(ent.groupId, ent.id)
                                            }
                                            if (disposed.get()) {
                                                busy = false
                                                return@launch
                                            }
                                            DataStore.dirty = false
                                            busy = false
                                            onBack()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Logs.w(e)
                                            if (!disposed.get()) {
                                                error = e.message ?: e.toString()
                                                busy = false
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        onDismiss = { menu = null },
                    )
                }
                EditorMenu.Move -> {
                    val groups = moveGroups
                    CouiChoiceDialog(
                        show = true,
                        title = stringResource(R.string.move),
                        items = groups.map { it.displayName() },
                        onPick = { i ->
                            menu = null
                            groups.getOrNull(i)?.let { moveTo(it) }
                        },
                        onDismiss = { menu = null },
                    )
                }
                EditorMenu.Discard -> {
                    UnsavedChangesDialog(
                        onSave = {
                            menu = null
                            if (!saving && !busy && !openingJson && !applyingRaw) save()
                        },
                        onDiscard = {
                            menu = null
                            if (!saving && !busy && !openingJson && !applyingRaw) {
                                DataStore.dirty = false
                                onBack()
                            }
                        },
                        onCancel = { menu = null },
                    )
                }
                null -> {}
            }
            textRow?.let { row ->
                val key = row.key
                if (key != null) {
                    val current = DataStore.profileCacheStore.getString(key) ?: row.defaultValue ?: ""
                    CouiTextInputDialog(
                        title = row.title,
                        initial = current,
                        onDismiss = { textRow = null },
                        onSave = { value ->
                            DataStore.profileCacheStore.putString(key, value)
                            DataStore.dirty = true
                            textRow = null
                            revision++
                        },
                        multiline = ProtocolBindings.isMultiline(type, key),
                    )
                }
            }
            jsonRow?.let { row ->
                val key = row.key
                if (key != null) {
                    val current = DataStore.profileCacheStore.getString(key).orEmpty()
                    ProtocolJsonDialog(
                        title = row.title,
                        initial = current,
                        requireObject = row.jsonRequireObject,
                        allowEmpty = row.jsonAllowEmpty,
                        onDismiss = { jsonRow = null },
                        onSave = { value ->
                            DataStore.profileCacheStore.putString(key, value)
                            DataStore.dirty = true
                            jsonRow = null
                            revision++
                        },
                    )
                }
            }
            if (chainEditor) {
                val ids = DataStore.profileCacheStore.getString("chainProxyIds").orEmpty()
                    .split(",").mapNotNull { it.trim().toLongOrNull() }
                ChainHopsDialog(
                    title = stringResource(R.string.validation_chain_hops),
                    profileId = profileId,
                    groupId = editingGroupId,
                    initialIds = ids,
                    onDismiss = { chainEditor = false },
                    onSave = { selected ->
                        DataStore.profileCacheStore.putString("chainProxyIds", selected.joinToString(","))
                        DataStore.dirty = true
                        chainEditor = false
                        revision++
                    },
                )
            }
            chainTestIds?.let { ids ->
                ChainStepTestDialog(
                    hopIds = ids,
                    groupId = editingGroupId,
                    onDismiss = { chainTestIds = null },
                )
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
        } else {
            // The revision read makes visibility recompute after every row edit.
            val store = DataStore.profileCacheStore
            sections.forEachIndexed { si, section ->
                val hasVisible = section.rows.any { protocolRowVisible(it, obSnapshot, visibilityRevision) }
                if (!hasVisible) return@forEachIndexed
                if (section.title != null) {
                    item(key = "cat-$si") { PreferenceCategory(title = section.title) }
                }
                item(key = "card-$si") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            section.rows.forEachIndexed { ri, row ->
                                if (!protocolRowVisible(row, obSnapshot, visibilityRevision)) return@forEachIndexed
                                item(key = "r-$si-${row.key ?: ri}") {
                                    val key = row.key
                                    val enabled = row.dependency?.let { store.getBoolean(it, false) } ?: true
                                    val summaryOverride = when {
                                        type == "chain" && key == "chainProxyIds" -> chainSummary
                                        row.kind == SettingRow.Kind.JSON && key != PROFILE_RAW_JSON_KEY ->
                                            jsonRowSummary(context, row)
                                        else -> null
                                    }
                                    val clickOverride: (() -> Unit)? = when {
                                        type == "chain" && key == "chainProxyIds" -> ({
                                            if (!saving && !busy && !openingJson && !applyingRaw) chainEditor = true
                                        })
                                        row.kind == SettingRow.Kind.JSON && key == PROFILE_RAW_JSON_KEY -> ({
                                            openRawJsonEditor()
                                        })
                                        row.kind == SettingRow.Kind.JSON -> ({
                                            if (!saving && !busy && !openingJson && !applyingRaw) jsonRow = row
                                        })
                                        else -> null
                                    }
                                    ProtocolRow(
                                        row = row,
                                        revision = revision,
                                        enabled = enabled && !saving && !busy && !openingJson && !applyingRaw,
                                        summaryOverride = summaryOverride,
                                        onClickOverride = clickOverride,
                                        onChanged = { revision++ },
                                        onMenu = { value ->
                                            val rowKey = row.key
                                            if (rowKey != null && !saving && !busy && !openingJson && !applyingRaw) {
                                                DataStore.profileCacheStore.putString(rowKey, value)
                                                DataStore.dirty = true
                                                revision++
                                            }
                                        },
                                        onText = {
                                            if (!saving && !busy && !openingJson && !applyingRaw) textRow = row
                                        },
                                    )
                                }
                                if (type == "chain" && row.key == "chainProxyIds") {
                                    item(key = "chain-test-$si") {
                                        val idle = !saving && !busy && !openingJson && !applyingRaw
                                        BasicComponent(
                                            title = stringResource(R.string.chain_test_hops),
                                            summary = stringResource(R.string.chain_test_hops_sum),
                                            enabled = idle,
                                            onClick = {
                                                if (idle) {
                                                    chainTestIds = store.getString("chainProxyIds").orEmpty()
                                                        .split(",")
                                                        .map { it.trim() }
                                                        .filter { it.isNotEmpty() }
                                                        .mapNotNull { it.toLongOrNull() }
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
        }
    }
}

@Composable
private fun ProtocolRow(
    row: SettingRow,
    revision: Int,
    enabled: Boolean,
    summaryOverride: String?,
    onClickOverride: (() -> Unit)?,
    onChanged: () -> Unit,
    onMenu: (String) -> Unit,
    onText: () -> Unit,
) {
    val store = DataStore.profileCacheStore
    val key = row.key ?: return
    if (onClickOverride != null) {
        BasicComponent(
            title = row.title,
            summary = summaryOverride ?: row.summary ?: "",
            enabled = enabled,
            onClick = onClickOverride,
        )
        return
    }
    when (row.kind) {
        SettingRow.Kind.SWITCH -> {
            val checked = remember(revision, key) { store.getBoolean(key, row.defaultValue == "true") }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { store.putBoolean(key, it); DataStore.dirty = true; onChanged() },
                title = row.title,
                summary = row.summary,
                enabled = enabled,
            )
        }
        SettingRow.Kind.MENU -> {
            val values = row.entryValues.ifEmpty { row.entries }
            val labels = row.entries.ifEmpty { values }
            val current = remember(revision, key) { store.getString(key) ?: row.defaultValue ?: "" }
            if (labels.isEmpty()) {
                BasicComponent(
                    title = row.title,
                    summary = summaryOverride ?: current,
                    enabled = enabled,
                )
            } else {
                val index = values.indexOf(current)
                val items = if (index >= 0) labels else labels + current
                OverlayDropdownPreference(
                    items = items,
                    selectedIndex = if (index >= 0) index else items.lastIndex,
                    title = row.title,
                    enabled = enabled,
                    onSelectedIndexChange = { i -> values.getOrNull(i)?.let(onMenu) },
                )
            }
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT, SettingRow.Kind.NUMBER -> {
            val value = remember(revision, key) { store.getString(key) ?: row.defaultValue ?: "" }
            BasicComponent(
                title = row.title,
                summary = summaryOverride ?: value.ifEmpty { row.summary ?: "" },
                enabled = enabled,
                onClick = onText,
            )
        }
        SettingRow.Kind.JSON -> {
            val value = remember(revision, key) { store.getString(key).orEmpty() }
            BasicComponent(
                title = row.title,
                summary = summaryOverride ?: value.ifEmpty { row.summary ?: "" },
                enabled = enabled,
                onClick = onText,
            )
        }
        else -> {
            BasicComponent(title = row.title, summary = summaryOverride ?: row.summary, enabled = enabled)
        }
    }
}

/**
 * Row visibility gating mirroring the View editors' setup hooks: multiplex custom rows only under Custom,
 * transport fields by transport type, TLS by its switch (and Reality/ECH by theirs), and no stale rows that the
 * save path would ignore (or that would show values the serializer drops in non-Custom mode).
 */
@Suppress("UNUSED_PARAMETER")
private fun protocolRowVisible(row: SettingRow, ob: Outbound?, revision: Int): Boolean {
    val key = row.key ?: return true
    val store = DataStore.profileCacheStore
    if (key.startsWith("multiplex.") && key != "multiplex.enabled") {
        if ((store.getString("multiplex.enabled") ?: "0") != MUX_CUSTOM.toString()) return false
        val mode = store.getString("multiplex.mode") ?: "max_streams"
        when (key) {
            "multiplex.max_streams" -> if (mode == "max_connections") return false
            "multiplex.max_connections", "multiplex.min_streams" -> if (mode != "max_connections") return false
            "multiplex.brutal.up_mbps", "multiplex.brutal.down_mbps" ->
                if (!store.getBoolean("multiplex.brutal.enabled", false)) return false
        }
    }
    if (key.startsWith("transport.") && key != "transport.type") {
        val transport = store.getString("transport.type") ?: "tcp"
        val hide = when (transport) {
            "ws" -> key in setOf("transport.method", "transport.service_name", "transport.idle_timeout", "transport.ping_timeout")
            "http" -> key in setOf("transport.service_name", "transport.max_early_data", "transport.early_data_header_name")
            "httpupgrade" -> key in setOf(
                "transport.method", "transport.service_name", "transport.max_early_data",
                "transport.early_data_header_name", "transport.idle_timeout", "transport.ping_timeout",
            )
            "grpc" -> key in setOf(
                "transport.host", "transport.path", "transport.method", "transport.headers",
                "transport.max_early_data", "transport.early_data_header_name",
            )
            "quic" -> true
            else -> key in setOf(
                "transport.host", "transport.path", "transport.method", "transport.headers",
                "transport.service_name", "transport.max_early_data", "transport.early_data_header_name",
                "transport.idle_timeout", "transport.ping_timeout",
            )
        }
        if (hide) return false
    }
    if (key.startsWith("tls.") && ob?.hasTls() == true) {
        val tlsEnabled = ob.mustTls() || store.getBoolean("tls.enabled", false)
        if (!tlsEnabled && key != "tls.enabled") return false
        if (key.startsWith("tls.reality.") && key != "tls.reality.enabled" &&
            !store.getBoolean("tls.reality.enabled", false)
        ) return false
        if (key.startsWith("tls.ech.") && key != "tls.ech.enabled" &&
            !store.getBoolean("tls.ech.enabled", false)
        ) return false
        if (key == "tls.fragment_fallback_delay" && (store.getString("tls.fragment") ?: "0") == "2") return false
    }
    return true
}

private fun jsonRowSummary(context: Context, row: SettingRow): String {
    val value = DataStore.profileCacheStore.getString(row.key.orEmpty()).orEmpty()
    if (value.isBlank()) return context.getString(R.string.zz_ui_dash)
    return context.getString(R.string.lines, value.split('\n').size)
}

/** The multi-line JSON editor behind a protocol row of [SettingRow.Kind.JSON] (custom's serverConfig). */
@Composable
private fun ProtocolJsonDialog(
    title: String,
    initial: String,
    requireObject: Boolean,
    allowEmpty: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val invalid = stringResource(R.string.raw_json_invalid)
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    CouiOverlayDialog(
        title = title,
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp)) {
                TextField(
                    value = value,
                    onValueChange = { value = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = title,
                    singleLine = false,
                    minLines = 6,
                    maxLines = 12,
                    textStyle = COUITheme.textStyles.bodyM.copy(fontFamily = FontFamily.Monospace),
                )
                val problem = error
                if (problem != null) {
                    Text(
                        text = problem,
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = {
                    if (!checking) {
                        val raw = value.trim()
                        checking = true
                        scope.launch {
                            val valid = try {
                                withContext(Dispatchers.IO) {
                                    when {
                                        raw.isEmpty() -> allowEmpty
                                        requireObject -> JsonInput.parseObjectOrNull(raw)?.let { allowEmpty || it.isNotEmpty() } ?: false
                                        else -> JsonInput.parseValue(raw) != null
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                false
                            }
                            checking = false
                            if (valid) onSave(raw) else error = invalid
                        }
                    }
                },
            ),
        )
    }
}

/** Chain hop picker: ordered selection over the current group's profiles, stored as comma-separated ids. */
@Composable
private fun ChainHopsDialog(
    title: String,
    profileId: Long,
    groupId: Long,
    initialIds: List<Long>,
    onDismiss: () -> Unit,
    onSave: (List<Long>) -> Unit,
) {
    val context = LocalContext.current
    var ids by remember { mutableStateOf(initialIds) }
    var options by remember { mutableStateOf<List<HopOption>?>(null) }
    var names by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(profileId, groupId) {
        try {
            val loaded = withContext(Dispatchers.IO) {
                val existing = ProfileManager.getProfiles(initialIds)
                val members = ProfileManager.members(groupId)
                val labels = HashMap<Long, String>()
                for (p in existing) labels[p.id] = p.displayName()
                for (p in members) labels[p.id] = p.displayName()
                val choices = members
                    .filter { it.id != profileId && it.type != "chain" && !it.outbound.invalid }
                    .map { HopOption(it.id, it.displayName(), it.displayType()) }
                choices to labels
            }
            options = loaded.first
            names = names + loaded.second
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            error = e.message ?: e.toString()
            options = emptyList()
        }
    }
    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    CouiOverlayDialog(
        title = title,
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                Modifier
                    .padding(horizontal = 24.dp)
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                val problem = error
                if (problem != null) {
                    Text(
                        text = problem,
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                ids.forEachIndexed { index, id ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = names[id] ?: context.getString(R.string.grp_missing_profile, id),
                            style = COUITheme.textStyles.bodyM,
                            color = COUITheme.colorScheme.labelPrimary,
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    val next = ids.toMutableList()
                                    val moved = next.removeAt(index)
                                    next.add(index - 1, moved)
                                    ids = next
                                }
                            },
                            enabled = index > 0,
                        ) {
                            Icon(
                                imageVector = COUIIcons.ExpandLess,
                                contentDescription = stringResource(R.string.move_up),
                            )
                        }
                        IconButton(
                            onClick = {
                                if (index < ids.lastIndex) {
                                    val next = ids.toMutableList()
                                    val moved = next.removeAt(index)
                                    next.add(index + 1, moved)
                                    ids = next
                                }
                            },
                            enabled = index < ids.lastIndex,
                        ) {
                            Icon(
                                imageVector = COUIIcons.ExpandMore,
                                contentDescription = stringResource(R.string.move_down),
                            )
                        }
                        IconButton(onClick = { ids = ids.filterIndexed { i, _ -> i != index } }) {
                            Icon(
                                imageVector = COUIIcons.Delete,
                                contentDescription = stringResource(R.string.delete),
                            )
                        }
                    }
                }
                val loadedOptions = options
                if (loadedOptions == null) {
                    Text(
                        text = stringResource(R.string.coui_loading),
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.labelSecondary,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        CardListGroup {
                            loadedOptions.forEach { option ->
                                item(key = option.id) {
                                    CheckboxPreference(
                                        title = option.name,
                                        summary = option.type,
                                        checked = option.id in ids,
                                        onCheckedChange = { checked ->
                                            ids = if (checked) {
                                                if (option.id in ids) ids else ids + option.id
                                            } else {
                                                ids.filter { it != option.id }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true, onClick = { onSave(ids) },
            ),
        )
    }
}
