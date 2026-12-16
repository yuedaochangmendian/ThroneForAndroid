package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.ui.json.ProfileJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    var entity by remember { mutableStateOf<ProxyEntity?>(null) }
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val invalidJson = stringResource(R.string.raw_json_invalid)

    /** [JsonEditPage] writes the key back formatted on save; a changed text is what the page saves. */
    fun openEditor() {
        DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
        onEditJson(DataStore.dirty)
    }

    fun save() {
        val raw = DataStore.profileCacheStore.getString(PROFILE_RAW_JSON_KEY) ?: text
        val obj = JsonInput.parseObjectOrNull(raw)
        if (obj == null || obj.isEmpty()) {
            Toast.makeText(context, invalidJson, Toast.LENGTH_SHORT).show()
            return
        }
        runOnDefaultDispatcher {
            try {
                saveRawJsonProfile(profileId, type, entity, name, obj)
                DataStore.dirty = false
                withContext(Dispatchers.Main) { onSaved() }
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) { error = e.message ?: e.toString() }
            }
        }
    }

    val requestBack: () -> Unit = {
        if (DataStore.dirty) confirmDiscard = true else onBack()
    }
    BackHandler(enabled = loaded) { requestBack() }

    LaunchedEffect(profileId, type) {
        // The JSON editor saved for a profile that is not stored yet: its text comes back here, and this page's
        // own Save writes it (the create is not done from the editor, so there is no second profile).
        val pending = JsonEditResult.take(profileId)
        runOnDefaultDispatcher {
            try {
                if (profileId > 0) {
                    val e = ProfileManager.getProfile(profileId)
                    if (e == null) {
                        // The row disappeared under us (deleted elsewhere): nothing to edit.
                        withContext(Dispatchers.Main) { onBack() }
                        return@runOnDefaultDispatcher
                    }
                    entity = e
                    DataStore.editingId = profileId
                    DataStore.editingGroup = e.groupId
                    val raw = pending?.text ?: e.outboundJson.takeIf { it.isNotBlank() } ?: "{}"
                    text = JsonInput.parseObjectOrNull(raw)?.let { ProfileJson.text(it) } ?: raw
                    name = e.name ?: JsonInput.parseObjectOrNull(raw)?.string("tag").orEmpty()
                } else {
                    DataStore.editingId = 0L
                    DataStore.editingGroup = GroupRepo.currentId()
                    text = pending?.text ?: "{}"
                }
                DataStore.profileCacheStore.putString(PROFILE_RAW_JSON_KEY, text)
                DataStore.dirty = pending?.dirty == true
                loaded = true
            } catch (e: Exception) {
                Logs.w(e)
                withContext(Dispatchers.Main) { error = e.message ?: e.toString() }
            }
        }
    }

    CouiPage(
        title = stringResource(R.string.profile_config),
        subtitle = name,
        modifier = modifier,
        onBack = requestBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        actions = {
            CouiCircleAction(
                icon = COUIIcons.Ok,
                contentDescription = stringResource(R.string.save),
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
                        } else {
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
                                onClick = { openEditor() },
                            )
                        }
                    }
                }
            }
        }
    }
}
