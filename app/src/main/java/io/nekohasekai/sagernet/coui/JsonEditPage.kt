package io.nekohasekai.sagernet.coui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.ui.json.JsonRelaxations
import io.nekohasekai.sagernet.ui.json.ProfileJson
import io.nekohasekai.sagernet.ui.json.engine.JsonTree
import io.nekohasekai.sagernet.ui.json.engine.SchemaStore
import io.nekohasekai.sagernet.ui.json.engine.Severity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * The JSON a [JsonEditPage] saved, waiting for the editor it was opened from.
 *
 * The navigation disposes the page below, so the result cannot travel back as a callback: the protocol editor takes
 * it when it loads again (its `LaunchedEffect` runs before the page is drawn), and a page that stayed composed follows
 * [revision] instead. Keyed by profile id (0 for a profile that is not stored yet).
 */
internal object JsonEditResult {

    /** The JSON to apply and whether the editor it returns to has edits to save. */
    class Result(val text: String, val dirty: Boolean)

    private val pending = HashMap<Long, Result>()
    private val _revision = MutableStateFlow(0L)

    /** Bumped on every save, so a still-composed editor re-reads the pending JSON. */
    val revision: StateFlow<Long> = _revision

    @Synchronized
    fun put(profileId: Long, text: String, dirty: Boolean) {
        pending[profileId] = Result(text, dirty)
        _revision.value = _revision.value + 1
    }

    /** The text saved for [profileId], removed; null when there is none. */
    @Synchronized
    fun take(profileId: Long): Result? = pending.remove(profileId)
}

/**
 * RawJsonEditorPage's Apply, shared with [JsonEditPage]: an unknown-type profile is its stored JSON, so it is created
 * or updated with a [RawJsonOutbound] and the name from its `tag` (or [name]). The test results of the old server are
 * cleared when the address changed (DialogEditProfile::accept); there is no model to compare, so the two JSON objects
 * are compared directly. Blocking: call from a background dispatcher.
 */
internal suspend fun saveRawJsonProfile(
    profileId: Long,
    type: String,
    entity: ProxyEntity?,
    name: String,
    obj: JsonObject,
) {
    val tag = obj.string("tag").ifEmpty { name }
    val compact = obj.toCompact()
    if (profileId == 0L) {
        val ob = RawJsonOutbound(type, obj).apply { this.name = tag }
        val created = ProfileManager.createProfile(DataStore.editingGroup, ob)
        ProfileManager.postUpdate(created.id)
        return
    }
    val e = entity ?: return
    val before = JsonInput.parseObjectOrNull(e.outboundJson)
    if (before?.string("server").orEmpty() != obj.string("server") ||
        (before?.int("server_port") ?: 0) != obj.int("server_port")
    ) {
        ProfileManager.clearTestResults(listOf(e.id))
    }
    e.name = tag
    e.outboundJson = compact
    ProfileManager.updateOutbound(e)
}

/** Errors of the schema check; 0 also when there is no schema for the roots (Xray shapes, unknown types). */
private fun schemaErrorCount(
    context: Context,
    text: String,
    roots: List<String>,
    relaxations: JsonRelaxations,
): Int {
    if (roots.isEmpty()) return 0
    val root = JsonTree.parse(text).root ?: return 0
    val schema = SchemaStore.get { context.applicationContext.assets.open(SchemaStore.ASSET) } ?: return 0
    val validator = SchemaStore.validator(schema, roots)?.also { relaxations.applyTo(it) } ?: return 0
    return validator.validate(root).count { it.severity == Severity.Error }
}

/**
 * The whole-profile JSON editor, in place of the View JsonEditorActivity: a multi-line text field over the
 * pretty-printed JSON, checked against the sing-box schema before the save.
 *
 * Two callers, told apart by [fromRaw]:
 * - [ProtocolEditorPage]'s "Edit as JSON": the JSON of the pending form edits, written back through
 *   [JsonEditResult] so the protocol editor reloads its outbound from it (nothing is stored yet — its own Save is).
 * - [RawJsonEditorPage] (a type with no typed editor): the stored JSON, saved here with [saveRawJsonProfile] the way
 *   that page's Apply does.
 *
 * Syntax errors block the save; schema problems only ask ("save anyway?"), like the View editor.
 */
@Composable
fun JsonEditPage(
    profileId: Long,
    type: String,
    fromRaw: Boolean,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
    entryDirty: Boolean = false,
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var baseline by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saveAnyway by remember { mutableIntStateOf(0) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var schemaRoots by remember { mutableStateOf<List<String>>(emptyList()) }
    var relaxations by remember { mutableStateOf(JsonRelaxations()) }
    val invalidJson = stringResource(R.string.raw_json_invalid)

    LaunchedEffect(profileId, type, fromRaw) {
        runOnDefaultDispatcher {
            try {
                // The page that opened this one is disposed by the navigation: its result is taken here, first.
                val pending = JsonEditResult.take(profileId)
                if (fromRaw) {
                    val e = if (profileId > 0) ProfileManager.getProfile(profileId) else null
                    DataStore.editingId = profileId
                    DataStore.editingGroup = e?.groupId ?: GroupRepo.currentId()
                    // The type is outside the schema; every key is a warning at most (ProfileSettingsActivity's custom page).
                    relaxations = JsonRelaxations(unknownKeysAsWarnings = true)
                    val raw = pending?.text
                        ?: DataStore.profileCacheStore.getString(PROFILE_RAW_JSON_KEY)
                        ?: e?.outboundJson.orEmpty()
                    text = pretty(raw)
                } else {
                    val e = if (profileId > 0) ProfileManager.getProfile(profileId) else null
                    if (profileId > 0 && e == null) {
                        // The row disappeared under us (deleted elsewhere): nothing to edit.
                        withContext(Dispatchers.Main) { onBack() }
                        return@runOnDefaultDispatcher
                    }
                    DataStore.editingId = profileId
                    DataStore.editingGroup = e?.groupId ?: GroupRepo.currentId()
                    // The stored outbound may not parse (an InvalidOutbound): the rows still come from the type.
                    val ob = e?.outbound?.takeIf { !it.invalid } ?: ProtocolBindings.create(type)
                    if (ob != null) {
                        schemaRoots = ProfileJson.schemaRoots(ob)
                        relaxations = ProfileJson.relaxations(ob)
                    }
                    val raw = pending?.text
                        ?: DataStore.profileCacheStore.getString(PROFILE_RAW_JSON_KEY)
                        ?: e?.outboundJson.orEmpty()
                    text = pretty(raw)
                }
                baseline = text
                loaded = true
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) { error = e.message ?: e.toString() }
            }
        }
    }

    /** Writes the text back: the protocol editor applies it on load, a raw profile is stored right here. */
    fun commit(value: String) {
        busy = true
        runOnDefaultDispatcher {
            try {
                val obj = JsonInput.parseObjectOrNull(value)
                if (obj == null || obj.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        busy = false
                        error = invalidJson
                    }
                    return@runOnDefaultDispatcher
                }
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, value)
                if (fromRaw && profileId > 0) {
                    // The name stays when the JSON carries no tag (RawJsonEditorPage's own Apply does the same).
                    val e = ProfileManager.getProfile(profileId)
                    saveRawJsonProfile(profileId, type, e, e?.name.orEmpty(), obj)
                    DataStore.dirty = false
                } else {
                    // Not stored yet: RawJsonEditorPage's own Save writes a new raw profile, the protocol editor's
                    // Save writes a new protocol one.
                    JsonEditResult.put(profileId, value, dirty = true)
                }
                withContext(Dispatchers.Main) { onSaved() }
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) {
                    busy = false
                    error = e.message ?: e.toString()
                }
            }
        }
    }

    /**
     * Leaves without a save: the text the page started with goes back to the editor that opened it, so the edits it
     * had pending survive the reload, and its Save state is the one it had before.
     */
    fun close() {
        if (loaded) JsonEditResult.put(profileId, baseline, entryDirty)
        onBack()
    }

    /** JsonEditorActivity's save: syntax blocks, schema problems ask, an unchanged text is just a close. */
    fun save() {
        if (busy) return
        val current = text
        if (current == baseline) {
            close()
            return
        }
        val obj = JsonInput.parseObjectOrNull(current)
        if (obj == null || obj.isEmpty()) {
            error = invalidJson
            return
        }
        busy = true
        runOnDefaultDispatcher {
            try {
                val errors = schemaErrorCount(context, current, schemaRoots, relaxations)
                withContext(Dispatchers.Main) {
                    busy = false
                    if (errors > 0) saveAnyway = errors else commit(current)
                }
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) {
                    busy = false
                    error = e.message ?: e.toString()
                }
            }
        }
    }

    val dirty = loaded && text != baseline
    val requestBack: () -> Unit = { if (dirty) confirmDiscard = true else close() }
    BackHandler(enabled = loaded) { requestBack() }

    CouiPage(
        title = stringResource(R.string.edit_as_json),
        subtitle = if (fromRaw) type else "",
        modifier = modifier,
        onBack = requestBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        actions = {
            CouiCircleAction(
                icon = COUIIcons.Ok,
                contentDescription = stringResource(R.string.save),
                enabled = loaded && !busy,
                container = true,
                onClick = { save() },
            )
        },
        overlays = {
            val msg = error
            if (msg != null) {
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.json_invalid),
                    summary = msg,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = { error = null },
                    onDismiss = { error = null },
                )
            }
            if (saveAnyway > 0) {
                val count = saveAnyway
                CouiConfirmDialog(
                    show = true,
                    title = stringResource(R.string.json_save_anyway_title),
                    summary = context.resources.getQuantityString(
                        R.plurals.json_save_anyway_message, count, count,
                    ),
                    confirmText = stringResource(R.string.json_save_anyway),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = {
                        saveAnyway = 0
                        commit(text)
                    },
                    onDismiss = { saveAnyway = 0 },
                )
            }
            if (confirmDiscard) {
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.unsaved_changes_prompt),
                    items = listOf(stringResource(R.string.save), stringResource(R.string.discard)),
                    onPick = { i ->
                        confirmDiscard = false
                        if (i == 0) save() else close()
                    },
                    onDismiss = { confirmDiscard = false },
                )
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = "…") }
        } else {
            item(key = "editor") {
                Box(
                    Modifier
                        .fillParentMaxHeight()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp)
                ) {
                    Card(modifier = Modifier.fillMaxSize()) {
                        TextField(
                            value = text,
                            onValueChange = { text = it },
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                            label = stringResource(R.string.edit_as_json),
                            singleLine = false,
                            // A tall field with the default minLines centres its text; asking for as many lines as
                            // fit keeps the document at the top like a code editor.
                            minLines = 40,
                            maxLines = Int.MAX_VALUE,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                        )
                    }
                }
            }
        }
    }
}

/** The stored text indented when it parses (the desktop dialog shows the indented object), else as it is; a blank
 *  document starts from an empty object, which is what both editors save. */
private fun pretty(raw: String): String {
    if (raw.isBlank()) return "{}"
    return JsonInput.parseObjectOrNull(raw)?.let { ProfileJson.text(it) } ?: raw
}
