package io.nekohasekai.sagernet.coui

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
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.ui.json.ProfileJson
import io.nekohasekai.sagernet.validation.Issue
import io.nekohasekai.sagernet.validation.Severity
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import moe.matsuri.nb4a.proxy.PreferenceBindingManager

/**
 * The Compose + COUI protocol editor: rows parsed from the protocol's preference XML, values held in the
 * profile cache store through the same [PreferenceBindingManager] the View editor used, saved through
 * ProfileManager. Validation runs the outbound's own Validate before save.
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
    val pbm = remember(type) { PreferenceBindingManager().also { ProtocolBindings.bind(type, it) } }
    val sections = remember(type) { SettingsXml.parse(context, ProtocolBindings.xmlRes(type)) }

    LaunchedEffect(profileId, type) {
        runOnDefaultDispatcher {
            val ob: Outbound
            if (profileId > 0) {
                val e = ProfileManager.getProfile(profileId)
                entity = e
                ob = e?.outbound ?: ProtocolBindings.create(type) ?: return@runOnDefaultDispatcher
                DataStore.editingId = profileId
                DataStore.editingGroup = e?.groupId ?: GroupRepo.currentId()
            } else {
                ob = ProtocolBindings.create(type) ?: return@runOnDefaultDispatcher
                DataStore.editingId = 0L
                DataStore.editingGroup = GroupRepo.currentId()
            }
            outbound = ob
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
            DataStore.profileCacheStore.putString(ProfileSettingsActivity_KEY_RAW_JSON, ProfileJson.text(ob))
            DataStore.dirty = false
            loaded = true
            revision++
        }
    }

    CouiPage(
        title = stringResource(R.string.profile_config),
        modifier = modifier,
        onBack = onBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
        actions = {
            TextButton(text = stringResource(R.string.save), onClick = {
                val ob = outbound ?: return@TextButton
                runOnDefaultDispatcher {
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
                        ProfileManager.createProfile(DataStore.editingGroup, ob)
                    } else {
                        val e = entity ?: return@runOnDefaultDispatcher
                        ProfileManager.updateOutbound(e.putOutbound(ob))
                    }
                    DataStore.dirty = false
                    onSaved()
                }
            })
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

private const val ProfileSettingsActivity_KEY_RAW_JSON = "serverRawJson"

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
