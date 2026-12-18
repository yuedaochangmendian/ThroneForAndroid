package io.nekohasekai.sagernet.coui.page

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.preference.SwitchWithDividerPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingSection
import io.nekohasekai.sagernet.coui.state.SettingsBehavior
import io.nekohasekai.sagernet.coui.state.SettingsRevision
import io.nekohasekai.sagernet.coui.state.SettingsXml
import io.nekohasekai.sagernet.coui.state.SettingValues
import io.nekohasekai.sagernet.coui.state.VirtualSettings
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.settingDisabled
import io.nekohasekai.sagernet.coui.ui.settingStartAction
import io.nekohasekai.sagernet.coui.ui.settingStatusSummary
import io.nekohasekai.sagernet.coui.ui.SettingDnsDialog
import io.nekohasekai.sagernet.coui.ui.SettingJsonDialog
import io.nekohasekai.sagernet.coui.ui.SettingMultiRow
import io.nekohasekai.sagernet.coui.ui.SettingTextDialog
import io.nekohasekai.sagernet.coui.ui.SettingUrlTestDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.R

/**
 * A settings sub-screen rendered from its upstream preference XML: every row keeps its key, title, summary,
 * entries and default, bound to the configuration store through the [SettingValues] registry (background /
 * notification permission action rows may replace the XML summary with their live system status). Action rows
 * (always-on VPN, battery, background restrictions, the JSON editors, the WARP entry) dispatch to the same
 * handlers the View screens used.
 */
@Composable
fun XmlSettingsPage(
    title: String,
    xmlRes: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    highlightKey: String? = null,
    onAction: (SettingRow) -> Unit = {},
) {
    val context = LocalContext.current
    SettingsRevision.install()
    val revision by SettingsRevision.version.collectAsStateWithLifecycle()
    val sections = remember(xmlRes) { SettingsXml.parse(context, xmlRes) }
    val listState = rememberLazyListState()
    var highlightedKey by remember(highlightKey) { mutableStateOf(highlightKey) }
    LaunchedEffect(highlightKey) {
        if (highlightKey != null) {
            highlightedKey = highlightKey
            kotlinx.coroutines.delay(2600)
            highlightedKey = null
        }
    }
    var textEdit by remember { mutableStateOf<SettingRow?>(null) }
    var dnsEdit by remember { mutableStateOf<SettingRow?>(null) }
    var jsonEdit by remember { mutableStateOf<SettingRow?>(null) }
    var urlTestEdit by remember { mutableStateOf<SettingRow?>(null) }
    var settingsError by remember { mutableStateOf<String?>(null) }
    val settingsTitle = stringResource(R.string.settings)
    val warpMode = remember(revision) { SettingValues.rawValue("warp_mode", "wireguard") ?: "wireguard" }
    LaunchedEffect(highlightKey, sections, warpMode) {
        val target = highlightKey ?: return@LaunchedEffect
        val targetSection = sections.indexOfFirst { section -> section.rows.any { it.key == target } }
        if (targetSection < 0) return@LaunchedEffect
        var itemIndex = 0
        for (index in 0 until targetSection) {
            val section = sections[index]
            if (isSectionHidden(section, warpMode, target)) continue
            if (section.title != null) itemIndex++
            itemIndex++
        }
        if (sections[targetSection].title != null) itemIndex++
        withFrameNanos { }
        listState.scrollToItem(itemIndex)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var statusRefresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) statusRefresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    CouiPage(
        title = title,
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        listState = listState,
        overlays = {
            val text = textEdit
            if (text != null) {
                SettingTextDialog(
                    row = text,
                    numeric = text.kind == SettingRow.Kind.NUMBER || SettingsBehavior.isNumeric(text.key),
                    multiline = text.kind == SettingRow.Kind.LIST_TEXT,
                    onDismiss = { textEdit = null },
                    onSave = { value ->
                        val key = text.key
                        if (key != null) {
                            when {
                                VirtualSettings.handles(key) -> {
                                    val problem = VirtualSettings.validate(key, value)
                                    if (problem != null) {
                                        settingsError = problem
                                    } else if (!VirtualSettings.setText(key, value)) {
                                        settingsError = SettingsBehavior.validateKey(key, value, text)
                                    }
                                }

                                // A list row lives as a JSON array in the store: writing it as a plain string would
                                // never be read back by the getStringList consumers.
                                text.kind == SettingRow.Kind.LIST_TEXT -> SettingValues.setListText(key, value)
                                else -> SettingValues.setRaw(key, value)
                            }
                        }
                        textEdit = null
                    },
                )
            }
            val dns = dnsEdit
            if (dns != null) {
                SettingDnsDialog(
                    row = dns,
                    onDismiss = { dnsEdit = null },
                    onSave = { value -> dns.key?.let { SettingValues.setRaw(it, value) }; dnsEdit = null },
                )
            }
            val json = jsonEdit
            if (json != null) {
                SettingJsonDialog(
                    row = json,
                    onDismiss = { jsonEdit = null },
                    onSave = { value -> json.key?.let { SettingValues.setRaw(it, value) }; jsonEdit = null },
                )
            }
            val url = urlTestEdit
            if (url != null) {
                SettingUrlTestDialog(
                    row = url,
                    onDismiss = { urlTestEdit = null },
                    onSave = { value, concurrent, timeout ->
                        url.key?.let { SettingValues.setRaw(it, value) }
                        DataStore.testConcurrent = concurrent
                        DataStore.urlTestTimeoutMs = timeout
                        urlTestEdit = null
                    },
                )
            }
            val problem = settingsError
            if (problem != null) {
                CouiConfirmDialog(
                    show = true,
                    title = settingsTitle,
                    summary = problem,
                    confirmText = stringResource(android.R.string.ok),
                    cancelText = null,
                    onConfirm = { settingsError = null },
                    onDismiss = { settingsError = null },
                )
            }
        },
    ) {
        sections.forEachIndexed { sectionIndex, section ->
            // The two WARP mode groups belong to the selected warp_mode (WireGuard vs MASQUE).
            if (isSectionHidden(section, warpMode, highlightKey)) return@forEachIndexed
            if (section.title != null) {
                item(key = "cat-$sectionIndex") { PreferenceCategory(title = section.title) }
            }
            item(key = "card-$sectionIndex") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        section.rows.forEachIndexed { rowIndex, row ->
                            item(key = "r-$sectionIndex-$rowIndex-${row.key}") {
                                val shouldBringIntoView = highlightKey != null && row.key == highlightKey
                                val requester = remember(row.key) { BringIntoViewRequester() }
                                val highlightColor by animateColorAsState(
                                    targetValue = if (highlightedKey != null && row.key == highlightedKey) {
                                        COUITheme.colorScheme.primary.copy(alpha = 0.15f)
                                    } else {
                                        Color.Transparent
                                    },
                                    label = "settingRowHighlight",
                                )
                                LaunchedEffect(shouldBringIntoView) {
                                    if (shouldBringIntoView) {
                                        withFrameNanos { }
                                        requester.bringIntoView()
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .bringIntoViewRequester(requester)
                                        .background(highlightColor),
                                ) {
                                    SettingRowView(
                                        row = row,
                                        revision = revision,
                                        statusRefresh = statusRefresh,
                                        disabled = settingDisabled(row),
                                        onAction = { onAction(row) },
                                        onEdit = { textEdit = row },
                                        onDns = { dnsEdit = row },
                                        onJson = { jsonEdit = row },
                                        onUrlTest = { urlTestEdit = row },
                                        onError = { settingsError = it },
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

private fun isSectionHidden(section: SettingSection, warpMode: String, highlightKey: String?): Boolean {
    if (highlightKey != null && section.rows.any { it.key == highlightKey }) return false
    return (section.key == "warpWireGuard" && warpMode == "masque") ||
        (section.key == "warpMasque" && warpMode != "masque")
}

@Composable
private fun SettingRowView(
    row: SettingRow,
    revision: Long,
    statusRefresh: Int,
    disabled: Boolean,
    onAction: () -> Unit,
    onEdit: () -> Unit,
    onDns: () -> Unit,
    onJson: () -> Unit,
    onUrlTest: () -> Unit,
    onError: (String) -> Unit,
) {
    val startAction = settingStartAction(row)
    when (row.kind) {
        SettingRow.Kind.SWITCH -> {
            val default = row.defaultValue == "true"
            val virtual = VirtualSettings.handles(row.key)
            val checked = remember(revision, row.key) {
                if (virtual) VirtualSettings.bool(row.key!!) else SettingValues.boolValue(row.key ?: "", default)
            }
            // Apps VPN mode: the row body opens the app list (which owns the mode controls) while the
            // switch on the right toggles the mode itself — the official Wi-Fi-style divided row.
            if (row.key in SWITCH_OPENS_PAGE) {
                SwitchWithDividerPreference(
                    checked = checked,
                    onCheckedChange = { on ->
                        row.key?.let { key ->
                            val problem = if (virtual) VirtualSettings.setBool(key, on) else SettingValues.setBool(key, on)
                            if (problem != null) onError(problem)
                        }
                    },
                    title = row.title,
                    summary = row.summary,
                    startAction = startAction,
                    enabled = !disabled,
                    onClick = onAction,
                )
                return
            }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { on ->
                    row.key?.let { key ->
                        val problem = if (virtual) VirtualSettings.setBool(key, on) else SettingValues.setBool(key, on)
                        if (problem != null) onError(problem)
                    }
                },
                title = row.title,
                summary = row.summary,
                startAction = startAction,
                enabled = !disabled,
            )
        }
        SettingRow.Kind.MENU -> {
            // Every menu row is a COUI dropdown preference: the selected entry is shown by the row itself,
            // and the choice is validated through the same SettingsBehavior rules before it is written.
            val values = row.entryValues.ifEmpty { row.entries }
            val index = remember(revision, row.key) { SettingValues.menuIndex(row) }
            val foreign = remember(revision, row.key, index) {
                if (index < 0) SettingValues.rawValue(row.key ?: "", row.defaultValue) else null
            }
            OverlayDropdownPreference(
                items = row.entries.ifEmpty { values },
                selectedIndex = index,
                title = row.title,
                summary = if (index < 0) foreign else row.summary,
                startAction = startAction,
                enabled = !disabled,
                showValue = index >= 0,
                onSelectedIndexChange = { i ->
                    val key = row.key
                    val value = values.getOrNull(i)
                    if (key != null && value != null) {
                        val problem = SettingsBehavior.validateKey(key, value, row)
                        if (problem != null) onError(problem) else SettingValues.setRaw(key, value)
                    }
                },
            )
        }
        SettingRow.Kind.TEXT, SettingRow.Kind.LIST_TEXT, SettingRow.Kind.NUMBER -> {
            val virtual = VirtualSettings.handles(row.key)
            val value = remember(revision, row.key) {
                when {
                    virtual -> VirtualSettings.text(row.key!!)
                    row.kind == SettingRow.Kind.LIST_TEXT -> SettingValues.listTextValue(row)
                    else -> SettingValues.textValue(row)
                }
            }
            BasicComponent(
                title = row.title,
                summary = when {
                    SettingsBehavior.isPassword(row.key) && value.isNotEmpty() ->
                        SettingsBehavior.passwordSummary(value)

                    else -> value.ifEmpty { row.summary ?: "" }
                },
                startAction = startAction,
                enabled = !disabled && (!virtual || VirtualSettings.enabled(row.key!!)),
                onClick = onEdit,
            )
        }
        SettingRow.Kind.URL_TEST, SettingRow.Kind.DNS_SERVER, SettingRow.Kind.JSON -> {
            val value = remember(revision, row.key) { SettingValues.textValue(row) }
            val onClick = when (row.kind) {
                SettingRow.Kind.URL_TEST -> onUrlTest
                SettingRow.Kind.DNS_SERVER -> onDns
                else -> onJson
            }
            val summary = when {
                SettingsBehavior.isPassword(row.key) && value.isNotEmpty() ->
                    SettingsBehavior.passwordSummary(value)

                row.kind == SettingRow.Kind.JSON && value.isNotEmpty() ->
                    stringResource(R.string.lines, value.lines().size)

                else -> value.ifEmpty { row.summary ?: "" }
            }
            BasicComponent(
                title = row.title,
                summary = summary,
                startAction = startAction,
                enabled = !disabled,
                onClick = onClick,
            )
        }
        SettingRow.Kind.MULTI -> SettingMultiRow(row = row, enabled = !disabled, revision = revision)
        SettingRow.Kind.ACTION -> {
            // Only rows that push a sub-page get the jump chevron; reset / permission / external
            // settings rows are plain actions (the MainActivity handler owns the actual behaviour).
            val navigates = row.fragment != null || row.key in NAVIGATE_ACTION_KEYS
            val summary = settingStatusSummary(row.key, statusRefresh) ?: row.summary
            if (navigates) {
                ArrowPreference(
                    title = row.title,
                    summary = summary,
                    startAction = startAction,
                    enabled = !disabled,
                    onClick = onAction,
                )
            } else {
                BasicComponent(
                    title = row.title,
                    summary = summary,
                    startAction = startAction,
                    enabled = !disabled,
                    onClick = onAction,
                )
            }
        }
        SettingRow.Kind.COLOR -> { /* no colour rows exist in the COUI settings XMLs */ }
        SettingRow.Kind.CATEGORY -> { /* headers are sections */ }
    }
}

/** Switch rows whose body also navigates, rendered as the official divided switch row. */
private val SWITCH_OPENS_PAGE = setOf("proxyApps")

/**
 * Action rows whose `onAction` pushes a COUI sub-page (the matching branches of
 * MainActivity.handleSettingsAction). Every other ACTION row runs an in-place action or opens
 * system settings, so it is rendered without a chevron.
 */
private val NAVIGATE_ACTION_KEYS = setOf(
    "settingsWarp",
    "dnsAdvanced",
    "dnsRouteOverride",
    "routeProfiles",
    "currentRouteProfile",
    "service_check_services",
)
