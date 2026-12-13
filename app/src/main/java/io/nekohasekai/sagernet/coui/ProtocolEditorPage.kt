package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.More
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
import io.nekohasekai.sagernet.ui.json.JsonEditorActivity
import io.nekohasekai.sagernet.ui.json.ProfileJson
import io.nekohasekai.sagernet.validation.Issue
import io.nekohasekai.sagernet.validation.Severity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.matsuri.nb4a.proxy.PreferenceBindingManager

/** The dialogs the editor's actions open, one at a time. */
private enum class EditorMenu { Actions, Delete, Move, Discard }

/**
 * The Compose + COUI protocol editor: rows parsed from the protocol's preference XML, values held in the
 * profile cache store through the same [PreferenceBindingManager] the View editor used, saved through
 * ProfileManager. Validation runs the outbound's own Validate before save.
 *
 * The actions are ProfileSettingsActivity's menu: remove (with its hop warning), move to another group, pin a
 * launcher shortcut and edit the whole ExportToJson in [JsonEditorActivity]; back asks before dropping edits.
 */
@Composable
fun ProtocolEditorPage(
    profileId: Long,
    type: String,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var entity by remember { mutableStateOf<ProxyEntity?>(null) }
    var outbound by remember { mutableStateOf<Outbound?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<EditorMenu?>(null) }
    var rawJsonSynced by remember { mutableStateOf("") }
    val pbm = remember(type) { PreferenceBindingManager().also { ProtocolBindings.bind(type, it) } }
    val sections = remember(type) { SettingsXml.parse(context, ProtocolBindings.xmlRes(type)) }
    val dataVersion = rememberDataVersion()
    val invalidJson = stringResource(R.string.raw_json_invalid)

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

    /** The JSON edited while the page was open replaces the outbound and the rows reload from it. */
    fun applyRawJson(text: String) {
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
            cacheOutbound(fresh)
            DataStore.dirty = true
            revision++
        }
    }

    val rawJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val text = DataStore.profileCacheStore.getString(PROFILE_RAW_JSON_KEY) ?: return@rememberLauncherForActivityResult
        if (text != rawJsonSynced) applyRawJson(text)
    }

    /** ProfileSettingsActivity.openRawJsonEditor: the pending edits go through the JSON, not just the stored profile. */
    fun openRawJsonEditor() {
        val ob = outbound ?: return
        runOnDefaultDispatcher {
            pbm.fromCacheAll(ob)
            ProtocolBindings.readUnbound(type, ob)
            val text = ProfileJson.text(ob)
            DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
            rawJsonSynced = text
            withContext(Dispatchers.Main) {
                rawJsonLauncher.launch(
                    JsonEditorActivity.intent(
                        context,
                        PROFILE_RAW_JSON_KEY,
                        schemaRoots = ProfileJson.schemaRoots(ob),
                        relaxations = ProfileJson.relaxations(ob),
                        title = context.getString(R.string.edit_as_json),
                    )
                )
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
                val ob = e?.outbound ?: ProtocolBindings.create(type) ?: return@runOnDefaultDispatcher
                outbound = ob
                cacheOutbound(ob)
                val text = ProfileJson.text(ob)
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
                rawJsonSynced = text
                DataStore.dirty = false
                loaded = true
                revision++
            } catch (e: Exception) {
                Logs.w(e)
                error = e.message ?: e.toString()
            }
        }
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
            val canDelete = profileId > 0 && loaded && ProfileManager.runningProfileId() != profileId
            if (canDelete) {
                IconButton(onClick = { menu = EditorMenu.Delete }) {
                    Icon(
                        imageVector = COUIIcons.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = colors.labelPrimary,
                    )
                }
            }
            IconButton(onClick = { menu = EditorMenu.Actions }) {
                Icon(
                    imageVector = COUIIcons.More,
                    contentDescription = null,
                    tint = colors.labelPrimary,
                )
            }
            TextButton(text = stringResource(R.string.save), onClick = { save() })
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
                ProtocolTextDialog(
                    title = row.title,
                    initial = value,
                    onDismiss = { edit = false },
                    onSave = { v -> store.putString(key, v); DataStore.dirty = true; edit = false; onChanged() },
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
) {
    var value by remember { mutableStateOf(initial) }
    val blur = panelBlur(io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults::dialog)
    io.github.suqi8.coui.kmp.overlay.OverlayDialog(
        show = true,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: io.github.suqi8.coui.kmp.layout.DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        title = title,
        onDismissRequest = onDismiss,
        customContent = {
            androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp)) {
                io.github.suqi8.coui.kmp.preference.InputPreference(
                    value = value, onValueChange = { value = it }, title = title,
                )
            }
        },
    ) {
        io.github.suqi8.coui.kmp.layout.DialogButtonBar(
            negative = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction(
                text = stringResource(android.R.string.cancel), onClick = onDismiss,
            ),
            positive = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction(
                text = stringResource(android.R.string.ok), recommended = true, onClick = { onSave(value) },
            ),
        )
    }
}
