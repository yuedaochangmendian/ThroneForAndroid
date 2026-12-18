package io.nekohasekai.sagernet.coui.page

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.DarkStyle
import io.nekohasekai.sagernet.coui.state.CouiAppearance
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingsRevision
import io.nekohasekai.sagernet.coui.state.SettingsXml
import io.nekohasekai.sagernet.coui.state.SettingValues
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.SettingMultiRow
import io.nekohasekai.sagernet.coui.ui.settingStartAction
import io.nekohasekai.sagernet.coui.ui.settingStatusSummary
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.utils.AppLocale
import kotlinx.coroutines.delay

/**
 * Appearance: the COUI colour-scheme modes (follow system / light / dark, Monet on/off), the material-blur
 * switch and the in-app language. The upstream 24 theme colours and AMOLED overlay are gone — COUI blue / Monet.
 */
@Composable
fun AppearancePage(onBack: () -> Unit, modifier: Modifier = Modifier, highlightKey: String? = null) {
    val context = LocalContext.current
    CouiAppearance.install()
    SettingsRevision.install()
    val revision by SettingsRevision.version.collectAsStateWithLifecycle()
    val night by CouiAppearance.night.collectAsStateWithLifecycle()
    val monet by CouiAppearance.monet.collectAsStateWithLifecycle()
    val blur by CouiAppearance.blur.collectAsStateWithLifecycle()
    val darkStyle by CouiAppearance.darkStyle.collectAsStateWithLifecycle()
    // COUI 2.2 exposes the platform dark style only where the device defines one (null = hidden row).
    val systemDarkStyle = COUITheme.systemDarkStyle
    val darkStyleOptions = remember { listOf<DarkStyle?>(null, DarkStyle.Enhanced, DarkStyle.Medium, DarkStyle.Gentle) }
    val darkStyleLabels = listOf(
        stringResource(R.string.coui_dark_style_follow_system),
        stringResource(R.string.coui_dark_style_enhanced),
        stringResource(R.string.coui_dark_style_medium),
        stringResource(R.string.coui_dark_style_gentle),
    )
    val darkStyleIndex = darkStyleOptions.indexOf(darkStyle).coerceAtLeast(0)

    // 0 follow system / 1 dark / 2 light / 3 follow battery saver — the upstream night_mode array order.
    val nightOptions = listOf(
        stringResource(R.string.follow_system),
        stringResource(R.string.enable),
        stringResource(R.string.disable),
        stringResource(R.string.follow_battery_saver),
    )
    val languageEntries = remember { context.resources.getStringArray(R.array.language_entries).toList() }
    val languageValues = remember { context.resources.getStringArray(R.array.language_values).toList() }
    // The profile-list and notification settings the View appearance screen held: the core reads these keys,
    // so they stay editable here rather than being stuck at their defaults.
    val extraSections = remember {
        SettingsXml.parse(context, R.xml.settings_appearance)
            .map { section -> section.copy(rows = section.rows.filter { it.key in APPEARANCE_KEYS }) }
            .filter { it.rows.isNotEmpty() }
    }
    val languageIndex = languageValues.indexOf(DataStore.appLanguage).coerceAtLeast(0)
    val listState = rememberLazyListState()
    var activeHighlight by remember(highlightKey) { mutableStateOf(highlightKey) }
    LaunchedEffect(highlightKey) {
        if (highlightKey != null) {
            activeHighlight = highlightKey
            delay(2600)
            activeHighlight = null
        }
    }
    LaunchedEffect(highlightKey, extraSections) {
        val key = highlightKey ?: return@LaunchedEffect
        val itemIndex = if (key in APPEARANCE_THEME_KEYS) {
            1
        } else {
            var index = 2
            var found: Int? = null
            for (section in extraSections) {
                if (section.title != null) index++
                if (section.rows.any { it.key == key }) {
                    found = index
                    break
                }
                index++
            }
            found ?: return@LaunchedEffect
        }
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
        title = stringResource(R.string.settings_appearance),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        listState = listState,
    ) {
        item(key = "cat-theme") { PreferenceCategory(title = stringResource(R.string.theme)) }
        item(key = "theme") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "night") {
                        AppearanceRowHighlight(activeHighlight == "night") {
                            OverlayDropdownPreference(
                                title = stringResource(R.string.night_mode),
                                items = nightOptions,
                                selectedIndex = night.coerceIn(0, nightOptions.lastIndex),
                                onSelectedIndexChange = { index -> CouiAppearance.setNight(index) },
                            )
                        }
                    }
                    if (systemDarkStyle != null) {
                        item(key = "dark-style") {
                            AppearanceRowHighlight(activeHighlight == "dark-style") {
                                OverlayDropdownPreference(
                                    title = stringResource(R.string.coui_dark_style),
                                    items = darkStyleLabels,
                                    selectedIndex = darkStyleIndex,
                                    onSelectedIndexChange = { index ->
                                        if (index in darkStyleOptions.indices) {
                                            CouiAppearance.setDarkStyle(darkStyleOptions[index])
                                        }
                                    },
                                )
                            }
                        }
                    }
                    item(key = "monet") {
                        AppearanceRowHighlight(activeHighlight == "monet") {
                            SwitchPreference(
                                checked = monet,
                                onCheckedChange = { CouiAppearance.setMonet(it) },
                                title = stringResource(R.string.use_system_theme),
                                summary = stringResource(R.string.use_system_theme_summary),
                            )
                        }
                    }
                    item(key = "blur") {
                        AppearanceRowHighlight(activeHighlight == "blur") {
                            SwitchPreference(
                                checked = blur,
                                onCheckedChange = { CouiAppearance.setBlur(it) },
                                title = stringResource(R.string.material_blur),
                                summary = stringResource(R.string.material_blur_summary),
                            )
                        }
                    }
                    item(key = "language") {
                        AppearanceRowHighlight(activeHighlight == "language") {
                            OverlayDropdownPreference(
                                title = stringResource(R.string.language),
                                items = languageEntries,
                                selectedIndex = languageIndex,
                                onSelectedIndexChange = { i ->
                                    languageValues.getOrNull(i)?.let { tag ->
                                        DataStore.appLanguage = tag
                                        AppLocale.apply(tag)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        extraSections.forEachIndexed { si, section ->
            if (section.title != null) {
                item(key = "extra-cat-$si") { PreferenceCategory(title = section.title) }
            }
            item(key = "extra-card-$si") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        section.rows.forEachIndexed { ri, row ->
                            item(key = "extra-$si-$ri-${row.key}") {
                                AppearanceRowHighlight(activeHighlight != null && activeHighlight == row.key) {
                                    AppearanceRow(row, revision, statusRefresh) { openNotificationSettings(context) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val APPEARANCE_THEME_KEYS = setOf("night", "dark-style", "monet", "blur", "language")

@Composable
private fun AppearanceRowHighlight(active: Boolean, content: @Composable () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    val highlightColor by animateColorAsState(
        targetValue = if (active) COUITheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent,
        label = "appearanceRowHighlight",
    )
    LaunchedEffect(active) {
        if (active) {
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
        content()
    }
}

/** The appearance keys this page owns beyond the COUI theme controls. */
private val APPEARANCE_KEYS = setOf(
    "showDirectSpeed", "showGroupInNotification", "notificationActions", "notificationPermission",
)

@Composable
private fun AppearanceRow(row: SettingRow, revision: Long, statusRefresh: Int, onPermission: () -> Unit) {
    val startAction = settingStartAction(row)
    when (row.kind) {
        SettingRow.Kind.SWITCH -> {
            val checked = remember(revision, row.key) {
                SettingValues.boolValue(row.key ?: "", row.defaultValue == "true")
            }
            SwitchPreference(
                checked = checked,
                onCheckedChange = { row.key?.let { key -> SettingValues.setBool(key, it) } },
                title = row.title,
                summary = row.summary,
                startAction = startAction,
            )
        }
        SettingRow.Kind.MULTI -> SettingMultiRow(row = row, enabled = true, revision = revision)
        else -> BasicComponent(
            title = row.title,
            summary = settingStatusSummary(row.key, statusRefresh) ?: row.summary,
            startAction = startAction,
            onClick = onPermission,
        )
    }
}

/** The app's notification settings, falling back to its details page (the View screen's two candidates). */
private fun openNotificationSettings(context: Context) {
    val details = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )
    val notifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    for (candidate in listOf(notifications, details)) {
        try {
            context.startActivity(candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
}
