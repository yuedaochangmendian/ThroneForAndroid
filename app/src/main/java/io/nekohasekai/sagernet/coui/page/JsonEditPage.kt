package io.nekohasekai.sagernet.coui.page

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.PROFILE_RAW_JSON_KEY
import io.nekohasekai.sagernet.coui.state.ProtocolBindings
import io.nekohasekai.sagernet.coui.state.RawJsonOutbound
import io.nekohasekai.sagernet.coui.ui.UnsavedChangesDialog
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPageScaffold
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.json.engine.JsonTree
import io.nekohasekai.sagernet.ui.json.engine.SchemaStore
import io.nekohasekai.sagernet.ui.json.engine.Severity
import io.nekohasekai.sagernet.ui.json.JsonRelaxations
import io.nekohasekai.sagernet.ui.json.ProfileJson
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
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
): Boolean {
    val tag = obj.string("tag").ifEmpty { name }
    val compact = obj.toCompact()
    if (profileId == 0L) {
        val ob = RawJsonOutbound(type, obj).apply { this.name = tag }
        val created = ProfileManager.createProfile(DataStore.editingGroup, ob)
        ProfileManager.postUpdate(created.id)
        return true
    }
    val e = entity ?: return false
    val before = JsonInput.parseObjectOrNull(e.outboundJson)
    if (before?.string("server").orEmpty() != obj.string("server") ||
        (before?.int("server_port") ?: 0) != obj.int("server_port")
    ) {
        ProfileManager.clearTestResults(listOf(e.id))
    }
    e.name = tag
    e.outboundJson = compact
    ProfileManager.updateOutbound(e)
    return true
}

/** What the JSON editor loads off the main thread before showing its field. */
private class JsonEditLoaded(
    val text: String,
    val fallbackRaw: String,
    val schemaRoots: List<String>,
    val relaxations: JsonRelaxations,
)

/**
 * Saves a potentially large editor text across configuration changes: short values go into the saved-state
 * Bundle as-is, longer ones are parked in the cache directory and only their path is saved.
 */
internal class LargeTextSaver(private val context: Context) : Saver<String, String> {
    override fun restore(value: String): String =
        if (value.startsWith(FILE_PREFIX)) {
            runCatching { File(value.removePrefix(FILE_PREFIX)).readText() }.getOrDefault("")
        } else {
            value
        }

    override fun SaverScope.save(value: String): String =
        if (value.length <= INLINE_LIMIT) {
            value
        } else {
            runCatching {
                val file = File(context.cacheDir, "editor_text_${value.hashCode()}.txt")
                file.writeText(value)
                FILE_PREFIX + file.absolutePath
            }.getOrDefault("")
        }

    private companion object {
        const val INLINE_LIMIT = 32_000
        const val FILE_PREFIX = "file://"
    }
}

/** Errors of the schema check; 0 also when there is no schema for the roots (unknown types). */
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
    val scope = rememberCoroutineScope()
    val disposed = remember { AtomicBoolean(false) }
    val textSaver = remember(context) { LargeTextSaver(context) }
    var text by rememberSaveable(profileId, type, fromRaw, stateSaver = textSaver) { mutableStateOf("") }
    var baseline by rememberSaveable(profileId, type, fromRaw, stateSaver = textSaver) { mutableStateOf("") }
    var loaded by rememberSaveable(profileId, type, fromRaw) { mutableStateOf(false) }
    var loadFailed by rememberSaveable(profileId, type, fromRaw) { mutableStateOf(false) }
    var fallbackRaw by rememberSaveable(profileId, type, fromRaw, stateSaver = textSaver) { mutableStateOf("") }
    var error by rememberSaveable(profileId, type, fromRaw) { mutableStateOf<String?>(null) }
    var saveAnyway by rememberSaveable(profileId, type, fromRaw) { mutableIntStateOf(0) }
    var confirmDiscard by rememberSaveable(profileId, type, fromRaw) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var schemaRoots by remember { mutableStateOf<List<String>>(emptyList()) }
    var relaxations by remember { mutableStateOf(JsonRelaxations()) }
    val invalidJson = stringResource(R.string.raw_json_invalid)

    DisposableEffect(Unit) { onDispose { disposed.set(true) } }

    // Schema information is not saved state: recompute it on IO after a rotation (the text itself is restored).
    LaunchedEffect(profileId, type, fromRaw) {
        val info = withContext(Dispatchers.IO) {
            runCatching {
                if (fromRaw) {
                    emptyList<String>() to JsonRelaxations(unknownKeysAsWarnings = true)
                } else {
                    val e = if (profileId > 0) ProfileManager.getProfile(profileId) else null
                    val ob = e?.outbound?.takeIf { !it.invalid } ?: ProtocolBindings.create(type)
                    (if (ob != null) ProfileJson.schemaRoots(ob) else emptyList()) to
                        (if (ob != null) ProfileJson.relaxations(ob) else JsonRelaxations())
                }
            }.getOrNull()
        }
        if (info != null) {
            schemaRoots = info.first
            relaxations = info.second
        }
    }

    LaunchedEffect(profileId, type, fromRaw) {
        if (loaded) return@LaunchedEffect
        try {
            val data = withContext(Dispatchers.IO) {
                // The page that opened this one is disposed by the navigation: its result is taken here, first.
                val pending = JsonEditResult.take(profileId)
                val e = if (profileId > 0) ProfileManager.getProfile(profileId) else null
                if (!fromRaw && profileId > 0 && e == null) return@withContext null
                DataStore.editingId = profileId
                DataStore.editingGroup = e?.groupId ?: GroupRepo.currentId()
                val cachedRaw = DataStore.profileCacheStore.getString(PROFILE_RAW_JSON_KEY)
                val roots: List<String>
                val rel: JsonRelaxations
                if (fromRaw) {
                    // The type is outside the schema; every key is a warning at most (ProfileSettingsActivity's custom page).
                    roots = emptyList()
                    rel = JsonRelaxations(unknownKeysAsWarnings = true)
                } else {
                    // The stored outbound may not parse (an InvalidOutbound): the rows still come from the type.
                    val ob = e?.outbound?.takeIf { !it.invalid } ?: ProtocolBindings.create(type)
                    roots = if (ob != null) ProfileJson.schemaRoots(ob) else emptyList()
                    rel = if (ob != null) ProfileJson.relaxations(ob) else JsonRelaxations()
                }
                val raw = pending?.text ?: cachedRaw ?: e?.outboundJson.orEmpty()
                val formatted = pretty(raw)
                JsonEditLoaded(formatted, cachedRaw.orEmpty(), roots, rel)
            }
            if (disposed.get()) return@LaunchedEffect
            if (data == null) {
                // The row disappeared under us (deleted elsewhere): nothing to edit.
                onBack()
                return@LaunchedEffect
            }
            schemaRoots = data.schemaRoots
            relaxations = data.relaxations
            fallbackRaw = data.fallbackRaw
            text = data.text
            baseline = data.text
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            val fallback = try {
                withContext(Dispatchers.IO) {
                    DataStore.profileCacheStore.getString(PROFILE_RAW_JSON_KEY).orEmpty()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ""
            }
            if (!disposed.get()) {
                fallbackRaw = fallback
                loadFailed = true
                error = e.message ?: e.toString()
            }
        }
    }

    /** Validates and writes the text back: the protocol editor applies it on load, a raw profile is stored here. */
    suspend fun commitInternal(value: String) {
        try {
            val obj = withContext(Dispatchers.IO) { JsonInput.parseObjectOrNull(value) }
            if (obj == null || obj.isEmpty()) {
                if (!disposed.get()) {
                    busy = false
                    error = invalidJson
                }
                return
            }
            if (!fromRaw) {
                // The parent editor applies the text through its own outbound type: refuse anything parseFromJson rejects
                // so a bad object never falls back to the old outbound and overwrites the user's JSON.
                val parsed = withContext(Dispatchers.IO) {
                    val target = ProtocolBindings.create(type) ?: return@withContext false
                    try {
                        target.parseFromJson(obj)
                    } catch (e: Exception) {
                        Logs.w(e)
                        false
                    }
                }
                if (!parsed) {
                    if (!disposed.get()) {
                        busy = false
                        error = invalidJson
                    }
                    return
                }
            }
            withContext(Dispatchers.IO) {
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, value)
            }
            if (fromRaw && profileId > 0) {
                // The name stays when the JSON carries no tag (RawJsonEditorPage's own Apply does the same).
                val saved = withContext(Dispatchers.IO) {
                    val e = ProfileManager.getProfile(profileId) ?: return@withContext false
                    saveRawJsonProfile(profileId, type, e, e.name.orEmpty(), obj)
                }
                if (!saved) {
                    if (!disposed.get()) {
                        busy = false
                        error = context.getString(R.string.grp_missing_profile, profileId)
                    }
                    return
                }
                withContext(Dispatchers.IO) { DataStore.dirty = false }
            } else {
                // Not stored yet: RawJsonEditorPage's own Save writes a new raw profile, the protocol editor's
                // Save writes a new protocol one.
                JsonEditResult.put(profileId, value, dirty = true)
            }
            if (disposed.get()) {
                busy = false
                return
            }
            busy = false
            onSaved()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) {
                busy = false
                error = e.message ?: e.toString()
            }
        }
    }

    /** Writes the text back: the protocol editor applies it on load, a raw profile is stored right here. */
    fun commit(value: String) {
        if (busy) return
        busy = true
        scope.launch { commitInternal(value) }
    }

    /**
     * Leaves without a save: the text the page started with goes back to the editor that opened it, so the edits it
     * had pending survive the reload, and its Save state is the one it had before.
     */
    fun close() {
        if (loaded) {
            JsonEditResult.put(profileId, baseline, entryDirty)
        } else if (loadFailed) {
            // The load failed before baseline existed: hand back the pending raw text so the parent's form edits are not lost.
            JsonEditResult.put(profileId, fallbackRaw, entryDirty)
        }
        onBack()
    }

    /** JsonEditorActivity's save: syntax blocks, schema problems ask, an unchanged text is just a close. */
    fun save() {
        if (busy || !loaded) return
        val current = text
        if (current == baseline) {
            close()
            return
        }
        busy = true
        scope.launch {
            try {
                val obj = withContext(Dispatchers.IO) { JsonInput.parseObjectOrNull(current) }
                if (obj == null || obj.isEmpty()) {
                    if (!disposed.get()) {
                        busy = false
                        error = invalidJson
                    }
                    return@launch
                }
                val errors = withContext(Dispatchers.IO) {
                    schemaErrorCount(context, current, schemaRoots, relaxations)
                }
                if (disposed.get()) {
                    busy = false
                    return@launch
                }
                if (errors > 0) {
                    saveAnyway = errors
                    busy = false
                } else {
                    commitInternal(current)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                if (!disposed.get()) {
                    busy = false
                    error = e.message ?: e.toString()
                }
            }
        }
    }

    val dirty = loaded && text != baseline
    val requestBack: () -> Unit = {
        if (!busy && (loaded || loadFailed)) {
            if (dirty) confirmDiscard = true else close()
        }
    }
    // Swallow back while loading (or on a failed load) so the parent's pending edits are never dropped.
    BackHandler(enabled = true) { requestBack() }

    CouiPageScaffold(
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
                UnsavedChangesDialog(
                    onSave = {
                        if (!busy) {
                            confirmDiscard = false
                            save()
                        }
                    },
                    onDiscard = {
                        if (!busy) {
                            confirmDiscard = false
                            close()
                        }
                    },
                    onCancel = { confirmDiscard = false },
                )
            }
        },
    ) { scope ->
        Box(Modifier.fillMaxSize().padding(scope.contentPadding)) {
            if (!loaded) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp),
                ) {
                    BasicComponent(title = stringResource(R.string.coui_loading))
                }
            } else {
                Card(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp),
                ) {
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
                        textStyle = COUITheme.textStyles.bodyS.copy(fontFamily = FontFamily.Monospace),
                    )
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
