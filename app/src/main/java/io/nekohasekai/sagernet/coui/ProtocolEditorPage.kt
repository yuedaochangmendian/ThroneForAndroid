package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.types.Shadowsocks
import io.nekohasekai.sagernet.outbound.types.shadowsocksPluginName
import io.nekohasekai.sagernet.ui.json.ProfileJson
import io.nekohasekai.sagernet.validation.Issue
import io.nekohasekai.sagernet.validation.Severity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.matsuri.nb4a.proxy.PreferenceBindingManager
import java.util.concurrent.atomic.AtomicBoolean

/** The dialogs the editor's actions open, one at a time. */
private enum class EditorMenu { Actions, Delete, Move, Discard }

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
    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var entity by remember { mutableStateOf<ProxyEntity?>(null) }
    var outbound by remember { mutableStateOf<Outbound?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var invalidProfile by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<EditorMenu?>(null) }
    var menuRow by remember { mutableStateOf<SettingRow?>(null) }
    var textRow by remember { mutableStateOf<SettingRow?>(null) }
    var rawJsonSynced by remember { mutableStateOf("") }
    val disposed = remember { AtomicBoolean(false) }
    val pbm = remember(type) { PreferenceBindingManager().also { ProtocolBindings.bind(type, it) } }
    val sections = remember(type) { SettingsXml.parse(context, ProtocolBindings.xmlRes(type)) }
    val dataVersion = rememberDataVersion()
    val invalidJson = stringResource(R.string.raw_json_invalid)

    DisposableEffect(Unit) { onDispose { disposed.set(true) } }

    /** The View editor's `init()`: the outbound into the cache, plus the rows no binding expresses. */
    suspend fun cacheOutbound(ob: Outbound) {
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
    fun applyRawJson(text: String, dirty: Boolean = true) {
        val fresh = ProtocolBindings.create(type)
        val obj = JsonInput.parseObjectOrNull(text)
        if (fresh == null || obj == null || obj.isEmpty() || !fresh.parseFromJson(obj)) {
            Toast.makeText(context, invalidJson, Toast.LENGTH_SHORT).show()
            DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, rawJsonSynced)
            return
        }
        rawJsonSynced = text
        outbound = fresh
        runOnDefaultDispatcher {
            try {
                cacheOutbound(fresh)
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
                DataStore.dirty = dirty
                revision++
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) { error = e.message ?: e.toString() }
            }
        }
    }

    /**
     * ProfileSettingsActivity.openRawJsonEditor: the pending edits go through the JSON, not just the stored profile.
     * The page is off screen while [JsonEditPage] is open (the navigation disposes it), so the result comes back
     * through [JsonEditResult] rather than a launcher.
     */
    fun openRawJsonEditor() {
        if (disposed.get()) return
        val ob = outbound
        val storedRaw = entity?.outboundJson
        val dirty = DataStore.dirty
        runOnDefaultDispatcher {
            try {
                val text = if (ob != null && !ob.invalid) {
                    pbm.fromCacheAll(ob)
                    ProtocolBindings.readUnbound(type, ob)
                    ProfileJson.text(ob)
                } else {
                    // The stored JSON does not parse into the type: the text is all there is to fix.
                    storedRaw.orEmpty().ifBlank { "{}" }
                }
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
                rawJsonSynced = text
                // The page may have been closed while the outbound was formatted: do not push from a dead page.
                if (disposed.get()) return@runOnDefaultDispatcher
                withContext(Dispatchers.Main) { onEditJson(dirty) }
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) { error = e.message ?: e.toString() }
            }
        }
    }

    /** ProfilesRepo's MoveToGroup: refused while either group's subscription rewrites it. */
    fun moveTo(target: ProxyGroup) {
        runOnDefaultDispatcher {
            try {
                val outcome = ProfileManager.moveToGroup(
                    listOf(profileId), target.id, SubscriptionClient.states.value.keys,
                )
                val refusal = outcome.refusal
                withContext(Dispatchers.Main) {
                    if (refusal != null) {
                        Toast.makeText(context, SubscriptionClient.refusalText(refusal), Toast.LENGTH_LONG).show()
                    } else {
                        DataStore.editingGroup = target.id
                        onBack()
                    }
                }
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) { error = e.message ?: e.toString() }
            }
        }
    }

    /** The save gate: field errors keep the editor open; warnings ask before saving. */
    fun save(confirmed: Boolean = false) {
        val ob = outbound ?: return
        // An InvalidOutbound has no fields to read back: nothing this editor could save.
        if (ob.invalid) return
        runOnDefaultDispatcher {
            try {
                pbm.fromCacheAll(ob)
                ProtocolBindings.readUnbound(type, ob)
                val formError = ProtocolBindings.validationError(type, ob)
                if (formError != null) {
                    withContext(Dispatchers.Main) { error = formError }
                    return@runOnDefaultDispatcher
                }
                val issues = ArrayList<Issue>()
                try {
                    ob.validate(issues, SettingsMapper.buildContext())
                } catch (e: Exception) {
                    Logs.w(e)
                }
                val firstError = issues.firstOrNull { it.severity == Severity.Error }
                if (firstError != null) {
                    withContext(Dispatchers.Main) { error = firstError.message }
                    return@runOnDefaultDispatcher
                }
                if (!confirmed) {
                    val messages = (ProtocolBindings.validationWarnings(type, ob) +
                        issues.filter { it.severity == Severity.Warning }.map { it.message })
                        .filter { it.isNotEmpty() }
                        .distinct()
                    if (messages.isNotEmpty()) {
                        withContext(Dispatchers.Main) { warnings = messages }
                        return@runOnDefaultDispatcher
                    }
                }
                if (profileId == 0L) {
                    val created = ProfileManager.createProfile(DataStore.editingGroup, ob)
                    ProfileManager.postUpdate(created.id)
                } else {
                    val e = entity ?: return@runOnDefaultDispatcher
                    // The stored test results describe the old server (DialogEditProfile::accept).
                    val stored = ProxyEntity.parseOutbound(e.type, e.outboundJson)
                    if (stored.getAddress() != ob.getAddress() || stored.getPort() != ob.getPort()) {
                        ProfileManager.clearTestResults(listOf(e.id))
                    }
                    ProfileManager.updateOutbound(e.putOutbound(ob))
                }
                DataStore.dirty = false
                withContext(Dispatchers.Main) { onSaved() }
            } catch (e: Exception) {
                Logs.w(e)
                val message = e.message ?: e.toString()
                withContext(Dispatchers.Main) { error = message }
            }
        }
    }

    val requestBack: () -> Unit = {
        if (DataStore.dirty) menu = EditorMenu.Discard else onBack()
    }
    BackHandler(enabled = loaded) { requestBack() }

    LaunchedEffect(profileId, type) {
        // Taken before the page is drawn: the JSON editor that opened this page saved here (it is disposed with
        // this one by the navigation, so its result cannot be a callback).
        val pending = JsonEditResult.take(profileId)
        runOnDefaultDispatcher {
            try {
                val e = if (profileId > 0) ProfileManager.getProfile(profileId) else null
                if (profileId > 0 && e == null) {
                    // The row disappeared under us (deleted elsewhere): nothing to edit.
                    withContext(Dispatchers.Main) { onBack() }
                    return@runOnDefaultDispatcher
                }
                entity = e
                DataStore.editingId = profileId
                DataStore.editingGroup = e?.groupId ?: GroupRepo.currentId()
                val stored = e?.outbound ?: ProtocolBindings.create(type) ?: return@runOnDefaultDispatcher
                // The JSON edited in JsonEditPage replaces the stored outbound, as applyRawJson does.
                val edited = pending?.let { result ->
                    val fresh = ProtocolBindings.create(type)
                    val obj = JsonInput.parseObjectOrNull(result.text)
                    if (fresh != null && obj != null && obj.isNotEmpty() && fresh.parseFromJson(obj)) fresh else null
                }
                val ob = edited ?: stored
                outbound = ob
                if (ob.invalid) {
                    // Unparsable stored JSON: there are no rows to edit and no outbound any action could save.
                    // The JSON editor is the way out, offered by the dialog below.
                    withContext(Dispatchers.Main) {
                        invalidProfile = true
                        loaded = false
                    }
                    return@runOnDefaultDispatcher
                }
                cacheOutbound(ob)
                val text = if (edited != null) pending.text else ProfileJson.text(ob)
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
                rawJsonSynced = text
                // The JSON editor returns the text it started with on a cancel: the pending edits stay pending.
                DataStore.dirty = pending?.dirty == true
                loaded = true
                revision++
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) { error = e.message ?: e.toString() }
            }
        }
    }

    // A page that stayed composed (no disposal) follows the JSON editor's saves instead of reloading.
    val jsonEditRevision by JsonEditResult.revision.collectAsStateWithLifecycle()
    LaunchedEffect(jsonEditRevision, loaded) {
        if (!loaded) return@LaunchedEffect
        val result = JsonEditResult.take(profileId) ?: return@LaunchedEffect
        applyRawJson(result.text, result.dirty)
    }

    CouiPage(
        title = stringResource(R.string.profile_config),
        subtitle = if (profileId > 0) entity?.displayName().orEmpty() else type,
        modifier = modifier,
        onBack = requestBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        actions = {
            val colors = COUITheme.colorScheme
            // Nothing here can act on an outbound that is not loaded (or is an InvalidOutbound).
            val ready = loaded && outbound?.invalid != true
            val canDelete = profileId > 0 && ready && ProfileManager.runningProfileId() != profileId
            if (canDelete) {
                IconButton(onClick = { menu = EditorMenu.Delete }) {
                    Icon(
                        imageVector = COUIIcons.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = colors.labelPrimary,
                    )
                }
            }
            IconButton(onClick = { menu = EditorMenu.Actions }, enabled = ready) {
                Icon(
                    imageVector = COUIIcons.More,
                    contentDescription = null,
                    tint = colors.labelPrimary,
                )
            }
            CouiCircleAction(
                icon = COUIIcons.Ok,
                contentDescription = stringResource(R.string.save),
                enabled = ready,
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
                    if (profileId == 0L || ProfileManager.runningProfileId() != profileId) {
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
                    if (profileId > 0 && android.os.Build.VERSION.SDK_INT >= 26) {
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
                            entries.getOrNull(i)?.second?.invoke()
                        },
                        onDismiss = { menu = null },
                    )
                }
                EditorMenu.Delete -> {
                    val name = entity?.displayName().orEmpty()
                    val warning = remember(profileId, dataVersion) { GroupRepo.hopWarning(listOf(profileId)) }
                    CouiConfirmDialog(
                        show = true,
                        title = pluralStringResource(R.plurals.confirm_remove_profiles, 1, 1),
                        summary = name + warning,
                        confirmText = stringResource(R.string.delete),
                        cancelText = stringResource(android.R.string.cancel),
                        destructive = true,
                        onConfirm = {
                            menu = null
                            DataStore.dirty = false
                            val ent = entity
                            if (ent == null) {
                                onBack()
                            } else {
                                runOnDefaultDispatcher {
                                    try {
                                        ProfileManager.deleteProfile(ent.groupId, ent.id)
                                        withContext(Dispatchers.Main) { onBack() }
                                    } catch (e: Exception) {
                                        Logs.w(e)
                                    }
                                }
                            }
                        },
                        onDismiss = { menu = null },
                    )
                }
                EditorMenu.Move -> {
                    val groups = remember(dataVersion) {
                        GroupRepo.all().filter { !it.archive && it.id != DataStore.editingGroup }
                    }
                    CouiChoiceDialog(
                        show = true,
                        title = stringResource(R.string.move),
                        items = groups.map { it.displayName() },
                        onPick = { i ->
                            menu = null
                            moveTo(groups[i])
                        },
                        onDismiss = { menu = null },
                    )
                }
                EditorMenu.Discard -> {
                    CouiChoiceDialog(
                        show = true,
                        title = stringResource(R.string.unsaved_changes_prompt),
                        items = listOf(stringResource(R.string.save), stringResource(R.string.discard)),
                        onPick = { i ->
                            menu = null
                            if (i == 0) {
                                save()
                            } else {
                                DataStore.dirty = false
                                onBack()
                            }
                        },
                        onDismiss = { menu = null },
                    )
                }
                null -> {}
            }
            menuRow?.let { row ->
                val key = row.key
                if (key != null) {
                    val values = row.entryValues.ifEmpty { row.entries }
                    val current = DataStore.profileCacheStore.getString(key) ?: row.defaultValue ?: ""
                    CouiChoiceDialog(
                        show = true,
                        title = row.title,
                        items = row.entries.ifEmpty { values },
                        onPick = { i ->
                            values.getOrNull(i)?.let { DataStore.profileCacheStore.putString(key, it) }
                            DataStore.dirty = true
                            menuRow = null
                            revision++
                        },
                        onDismiss = { menuRow = null },
                    )
                }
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
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
        } else {
            sections.forEachIndexed { si, section ->
                if (section.title != null) {
                    item(key = "cat-$si") { PreferenceCategory(title = section.title) }
                }
                item(key = "card-$si") {
                    Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        CardListGroup {
                            section.rows.forEachIndexed { ri, row ->
                                item(key = "r-$si-$ri-${row.key}") {
                                    ProtocolRow(
                                        row = row,
                                        revision = revision,
                                        onChanged = { revision++ },
                                        onMenu = { menuRow = row },
                                        onText = { textRow = row },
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

@Composable
private fun ProtocolRow(
    row: SettingRow,
    revision: Int,
    onChanged: () -> Unit,
    onMenu: () -> Unit,
    onText: () -> Unit,
) {
    val store = DataStore.profileCacheStore
    val key = row.key ?: return
    when (row.kind) {
        SettingRow.Kind.SWITCH -> {
            val checked = remember(revision, key) { store.getBoolean(key, row.defaultValue == "true") }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { store.putBoolean(key, it); DataStore.dirty = true; onChanged() },
                title = row.title,
                summary = row.summary,
            )
        }
        SettingRow.Kind.MENU -> {
            val values = row.entryValues.ifEmpty { row.entries }
            val current = remember(revision, key) { store.getString(key) ?: row.defaultValue ?: "" }
            val index = values.indexOf(current)
            BasicComponent(
                title = row.title,
                summary = row.entries.getOrNull(index) ?: current,
                onClick = onMenu,
            )
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT -> {
            val value = remember(revision, key) { store.getString(key) ?: row.defaultValue ?: "" }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                onClick = onText,
            )
        }
        else -> {
            BasicComponent(title = row.title, summary = row.summary)
        }
    }
}
