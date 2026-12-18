package io.nekohasekai.sagernet.coui.page

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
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
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.nekohasekai.sagernet.coui.state.PROFILE_RAW_JSON_KEY
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ui.json.ProfileJson
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The off-main-thread snapshot [RawJsonEditorPage] shows when it loads. */
private class LoadedRawJson(
    val entity: ProxyEntity?,
    val name: String,
    val text: String,
    val dirty: Boolean,
)

/**
 * The editor of a profile whose type this build has no typed editor for (tailscale, a type ported later, a
 * hand-written config): its stored JSON is edited whole in [JsonEditPage] and saved verbatim, the way the
 * desktop's custom / unknown-type profiles keep their text.
 *
 * Unlike [ProtocolEditorPage] it never runs the type's Validate (there is no model to run it on) — only a JSON object
 * that parses can be saved, as ProfileSettingsActivity's raw JSON path does.
 */
@Composable
fun RawJsonEditorPage(
    profileId: Long,
    type: String,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onEditJson: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val disposed = remember { AtomicBoolean(false) }
    val textSaver = remember(context) { LargeTextSaver(context) }
    var entity by remember { mutableStateOf<ProxyEntity?>(null) }
    var name by rememberSaveable(profileId, type) { mutableStateOf("") }
    // The page's own text is the only content source: the shared PROFILE_RAW_JSON_KEY is a handoff for JsonEditPage
    // and is never read back here (a new profile starts from its own text/entity, never another profile's cache).
    var text by rememberSaveable(profileId, type, stateSaver = textSaver) { mutableStateOf("") }
    var loaded by rememberSaveable(profileId, type) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable(profileId, type) { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable(profileId, type) { mutableStateOf(false) }
    val invalidJson = stringResource(R.string.raw_json_invalid)

    DisposableEffect(Unit) { onDispose { disposed.set(true) } }

    /** Opens [JsonEditPage] on the current text; the shared key only carries this page's own text over. */
    fun openEditor() {
        if (!loaded || busy || disposed.get()) return
        val snapshot = text
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, snapshot)
                }
                if (disposed.get()) {
                    busy = false
                    return@launch
                }
                busy = false
                onEditJson(DataStore.dirty)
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

    fun save() {
        if (!loaded || busy || disposed.get()) return
        val raw = text
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val obj = JsonInput.parseObjectOrNull(raw)
                    if (obj == null || obj.isEmpty()) return@withContext RawSaveResult.Invalid
                    val current = if (profileId > 0) {
                        ProfileManager.getProfile(profileId) ?: return@withContext RawSaveResult.Missing
                    } else {
                        entity
                    }
                    if (!saveRawJsonProfile(profileId, type, current, name, obj)) {
                        return@withContext RawSaveResult.Missing
                    }
                    DataStore.dirty = false
                    RawSaveResult.Saved
                }
                if (disposed.get()) {
                    busy = false
                    return@launch
                }
                when (result) {
                    RawSaveResult.Invalid -> {
                        busy = false
                        snackbar.showSnackbar(invalidJson)
                    }
                    RawSaveResult.Missing -> {
                        busy = false
                        error = context.getString(R.string.grp_missing_profile, profileId)
                    }
                    RawSaveResult.Saved -> {
                        busy = false
                        onSaved()
                    }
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

    val requestBack: () -> Unit = {
        if (!busy) {
            if (DataStore.dirty) confirmDiscard = true else onBack()
        }
    }
    BackHandler(enabled = loaded) { requestBack() }

    // A page that stayed composed follows the JSON editor's saves/cancels through JsonEditResult.
    val jsonEditRevision by JsonEditResult.revision.collectAsStateWithLifecycle()
    LaunchedEffect(jsonEditRevision, loaded) {
        if (!loaded) return@LaunchedEffect
        val result = JsonEditResult.take(profileId) ?: return@LaunchedEffect
        text = result.text
        DataStore.dirty = result.dirty
    }

    LaunchedEffect(profileId, type) {
        if (loaded) return@LaunchedEffect
        try {
            val data = withContext(Dispatchers.IO) {
                // The JSON editor saved for a profile that is not stored yet: its text comes back here, and this
                // page's own Save writes it (the create is not done from the editor, so there is no second profile).
                val pending = JsonEditResult.take(profileId)
                val loadedData = if (profileId > 0) {
                    val e = ProfileManager.getProfile(profileId) ?: return@withContext null
                    DataStore.editingId = profileId
                    DataStore.editingGroup = e.groupId
                    val raw = pending?.text ?: e.outboundJson.takeIf { it.isNotBlank() } ?: "{}"
                    val formatted = JsonInput.parseObjectOrNull(raw)?.let { ProfileJson.text(it) } ?: raw
                    val shownName = e.name ?: JsonInput.parseObjectOrNull(raw)?.string("tag").orEmpty()
                    LoadedRawJson(e, shownName, formatted, pending?.dirty == true)
                } else {
                    DataStore.editingId = 0L
                    DataStore.editingGroup = GroupRepo.currentId()
                    LoadedRawJson(null, "", pending?.text ?: "{}", pending?.dirty == true)
                }
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, loadedData.text)
                loadedData
            }
            if (disposed.get()) return@LaunchedEffect
            if (data == null) {
                // The row disappeared under us (deleted elsewhere): nothing to edit.
                onBack()
                return@LaunchedEffect
            }
            entity = data.entity
            name = data.name
            text = data.text
            DataStore.dirty = data.dirty
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            if (!disposed.get()) error = e.message ?: e.toString()
        }
    }

    CouiPage(
        title = stringResource(R.string.profile_config),
        subtitle = name,
        modifier = modifier,
        onBack = requestBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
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
                    title = stringResource(R.string.profile_config),
                    summary = msg,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = stringResource(android.R.string.cancel),
                    onConfirm = { error = null },
                    onDismiss = { error = null },
                )
            }
            if (confirmDiscard) {
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.unsaved_changes_prompt),
                    items = listOf(stringResource(R.string.save), stringResource(R.string.discard)),
                    onPick = { i ->
                        confirmDiscard = false
                        if (i == 0) {
                            save()
                        } else if (!busy) {
                            DataStore.dirty = false
                            onBack()
                        }
                    },
                    onDismiss = { confirmDiscard = false },
                )
            }
        },
    ) {
        if (!loaded) {
            item(key = "loading") { BasicComponent(title = stringResource(R.string.coui_loading)) }
        } else {
            item(key = "cat-raw") { PreferenceCategory(title = stringResource(R.string.edit_as_json)) }
            item(key = "raw") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "raw-type") {
                            BasicComponent(
                                title = stringResource(R.string.grp_type),
                                summary = type,
                            )
                        }
                        item(key = "raw-name") {
                            BasicComponent(
                                title = stringResource(R.string.profile_name),
                                summary = name.ifEmpty { "—" },
                            )
                        }
                        item(key = "raw-edit") {
                            BasicComponent(
                                title = stringResource(R.string.edit_as_json),
                                enabled = !busy,
                                onClick = { openEditor() },
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class RawSaveResult { Invalid, Missing, Saved }
