package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import io.nekohasekai.sagernet.coui.kit.BasicComponent
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.IconButton
import io.nekohasekai.sagernet.coui.kit.InputPreference
import io.nekohasekai.sagernet.coui.kit.KitDialog
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.SwitchPreference
import io.nekohasekai.sagernet.coui.kit.KitUnsavedChangesDialog
import io.nekohasekai.sagernet.coui.kit.kitAction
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
    var invalidProfile by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<EditorMenu?>(null) }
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
                io.nekohasekai.sagernet.outbound.types.shadowsocksPluginName(
                    (ob as io.nekohasekai.sagernet.outbound.types.Shadowsocks).plugin
                ),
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

    /** The save gate: field errors keep the editor open; a new profile is created, an existing one updated. */
    fun save() {
        val ob = outbound ?: return
        // An InvalidOutbound has no fields to read back: nothing this editor could save.
        if (ob.invalid) return
        runOnDefaultDispatcher {
            try {
                pbm.fromCacheAll(ob)
                ProtocolBindings.readUnbound(type, ob)
                val issues = ArrayList<Issue>()
                try {
                    ob.validate(issues, SettingsMapper.buildContext())
                } catch (e: Exception) {
                    Logs.w(e)
                }
                val firstError = issues.firstOrNull { it.severity == Severity.Error }
                if (firstError != null) {
                    error = firstError.message
                    return@runOnDefaultDispatcher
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
                error = e.message ?: e.toString()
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
            // Nothing here can act on an outbound that is not loaded (or is an InvalidOutbound).
            val ready = loaded && outbound?.invalid != true
            val canDelete = profileId > 0 && ready && ProfileManager.runningProfileId() != profileId
            if (canDelete) {
                IconButton(onClick = { menu = EditorMenu.Delete }) {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = KitIcons.Delete,
                        contentDescription = stringResource(R.string.delete),
                    )
                }
            }
            IconButton(onClick = { menu = EditorMenu.Actions }, enabled = ready) {
                Icon(
                    modifier = Modifier.size(24.dp),
                    imageVector = KitIcons.More,
                    contentDescription = stringResource(R.string.grp_more_options),
                )
            }
            CouiCircleAction(
                icon = KitIcons.Ok,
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
                    val items = ArrayList<String>()
                    val actions = ArrayList<() -> Unit>()
                    // Like the list: the started profile can be edited, not deleted.
                    if (profileId == 0L || ProfileManager.runningProfileId() != profileId) {
                        items.add(stringResource(R.string.delete))
                        actions.add {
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
                        items.add(stringResource(R.string.move)); actions.add { menu = EditorMenu.Move }
                    }
                    if (profileId > 0 && android.os.Build.VERSION.SDK_INT >= 26) {
                        items.add(stringResource(R.string.create_shortcut))
                        actions.add {
                            val ent = entity
                            if (ent != null) pinProfileShortcut(context, ent.id, ent.displayName())
                        }
                    }
                    items.add(stringResource(R.string.edit_as_json)); actions.add { openRawJsonEditor() }
                    CouiChoiceDialog(
                        show = true,
                        title = entity?.displayName() ?: stringResource(R.string.profile_config),
                        items = items,
                        onPick = { i ->
                            menu = null
                            actions[i].invoke()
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
                    KitUnsavedChangesDialog(
                        onSave = {
                            menu = null
                            save()
                        },
                        onDiscard = {
                            menu = null
                            DataStore.dirty = false
                            onBack()
                        },
                        onCancel = { menu = null },
                    )
                }
                null -> {}
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = "…") }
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
                                    ProtocolRow(row, revision) { revision++ }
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
private fun ProtocolRow(row: SettingRow, revision: Int, onChanged: () -> Unit) {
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
            var pick by remember { mutableStateOf(false) }
            BasicComponent(
                title = row.title,
                summary = row.entries.getOrNull(index) ?: current,
                onClick = { pick = true },
            )
            if (pick) {
                CouiChoiceDialog(
                    show = true,
                    title = row.title,
                    items = row.entries.ifEmpty { values },
                    onPick = { i ->
                        values.getOrNull(i)?.let { store.putString(key, it) }
                        DataStore.dirty = true; pick = false; onChanged()
                    },
                    onDismiss = { pick = false },
                )
            }
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT -> {
            val value = remember(revision, key) { store.getString(key) ?: row.defaultValue ?: "" }
            var edit by remember { mutableStateOf(false) }
            BasicComponent(
                title = row.title,
                summary = value.ifEmpty { row.summary ?: "" },
                onClick = { edit = true },
            )
            if (edit) {
                val multiline = row.kind == SettingRow.Kind.LIST_TEXT ||
                    row.dialogMessage?.contains("line", ignoreCase = true) == true
                ProtocolTextDialog(
                    title = row.title,
                    initial = value,
                    onDismiss = { edit = false },
                    onSave = { v -> store.putString(key, v); DataStore.dirty = true; edit = false; onChanged() },
                    multiline = multiline,
                    message = row.dialogMessage,
                )
            }
        }
        else -> {
            BasicComponent(title = row.title, summary = row.summary)
        }
    }
}

@Composable
private fun ProtocolTextDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    multiline: Boolean = false,
    message: String? = null,
) {
    var value by remember { mutableStateOf(initial) }
    val colors = CouiPageDefaults.themeColors()
    KitDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = title,
        confirmAction = kitAction(
            text = stringResource(android.R.string.ok),
            onClick = { onSave(value) },
            primary = true,
        ),
        dismissAction = kitAction(
            text = stringResource(android.R.string.cancel),
            onClick = onDismiss,
        ),
    ) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            if (multiline) {
                CouiMultilineField(value = value, onValueChange = { value = it }, label = title)
            } else {
                InputPreference(
                    value = value,
                    onValueChange = { value = it },
                    title = title,
                )
            }
            if (!message.isNullOrEmpty()) {
                Text(
                    text = message,
                    kind = CouiTextKind.ItemSummary,
                    color = colors.summary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
