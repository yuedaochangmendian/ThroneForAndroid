package io.nekohasekai.sagernet.coui.page

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SlideSelectPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.nekohasekai.sagernet.coui.state.CouiAppearance
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingsRevision
import io.nekohasekai.sagernet.coui.state.SettingsXml
import io.nekohasekai.sagernet.coui.state.SettingValues
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.SettingMultiRow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.utils.AppLocale

/**
 * Appearance: the COUI colour-scheme modes (follow system / light / dark, Monet on/off), the material-blur
 * switch and the in-app language. The upstream 24 theme colours and AMOLED overlay are gone — COUI blue / Monet.
 */
@Composable
fun AppearancePage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    CouiAppearance.install()
    SettingsRevision.install()
    val revision by SettingsRevision.version.collectAsStateWithLifecycle()
    val night by CouiAppearance.night.collectAsStateWithLifecycle()
    val monet by CouiAppearance.monet.collectAsStateWithLifecycle()
    val blur by CouiAppearance.blur.collectAsStateWithLifecycle()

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
    var pickLanguage by remember { mutableStateOf(false) }

    CouiPage(
        title = stringResource(R.string.settings_appearance),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        overlays = {
            if (pickLanguage) {
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.language),
                    items = languageEntries,
                    onPick = { i ->
                        languageValues.getOrNull(i)?.let { tag ->
                            DataStore.appLanguage = tag
                            AppLocale.apply(tag)
                        }
                        pickLanguage = false
                    },
                    onDismiss = { pickLanguage = false },
                )
            }
        },
    ) {
        item(key = "cat-theme") { PreferenceCategory(title = stringResource(R.string.theme)) }
        item(key = "theme") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "night") {
                        // Four modes cycle in place — the official slide-select row.
                        SlideSelectPreference(
                            title = stringResource(R.string.night_mode),
                            selectionText = nightOptions.getOrElse(night.coerceIn(0, 3)) { "" },
                            summary = stringResource(R.string.coui_tab_cycle_hint),
                            onClick = { CouiAppearance.setNight((night + 1) % nightOptions.size) },
                        )
                    }
                    item(key = "monet") {
                        SwitchPreference(
                            checked = monet,
                            onCheckedChange = { CouiAppearance.setMonet(it) },
                            title = stringResource(R.string.use_system_theme),
                            summary = stringResource(R.string.use_system_theme_summary),
                        )
                    }
                    item(key = "blur") {
                        SwitchPreference(
                            checked = blur,
                            onCheckedChange = { CouiAppearance.setBlur(it) },
                            title = stringResource(R.string.material_blur),
                            summary = stringResource(R.string.material_blur_summary),
                        )
                    }
                    item(key = "language") {
                        BasicComponent(
                            title = stringResource(R.string.language),
                            summary = languageEntries.getOrElse(languageIndex) { "" },
                            onClick = { pickLanguage = true },
                        )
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
                                AppearanceRow(row, revision) { openNotificationSettings(context) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The appearance keys this page owns beyond the COUI theme controls. */
private val APPEARANCE_KEYS = setOf(
    "alwaysShowAddress", "compactProfileRows", "compactGroupCards", "show_config_security",
    "showDirectSpeed", "showGroupInNotification", "notificationActions", "notificationPermission",
)

@Composable
private fun AppearanceRow(row: SettingRow, revision: Long, onPermission: () -> Unit) {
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
            )
        }
        SettingRow.Kind.MULTI -> SettingMultiRow(row = row, enabled = true, revision = revision)
        else -> BasicComponent(title = row.title, summary = row.summary, onClick = onPermission)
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
