package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.utils.AppLocale
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.basic.BasicComponent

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
    var pickNight by remember { mutableStateOf(false) }
    var pickLanguage by remember { mutableStateOf(false) }

    CouiPage(
        title = stringResource(R.string.settings_appearance),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        overlays = {
            if (pickNight) {
                CouiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.night_mode),
                    items = nightOptions,
                    onPick = { CouiAppearance.setNight(it); pickNight = false },
                    onDismiss = { pickNight = false },
                )
            }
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
                        BasicComponent(
                            title = stringResource(R.string.night_mode),
                            summary = nightOptions.getOrElse(night.coerceIn(0, 3)) { "" },
                            onClick = { pickNight = true },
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

        // The profile-list and notification settings the View appearance screen held: the core reads these keys,
        // so they stay editable here rather than being stuck at their defaults.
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
private fun openNotificationSettings(context: android.content.Context) {
    val details = android.content.Intent(
        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        android.net.Uri.fromParts("package", context.packageName, null),
    )
    val notifications = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
    for (candidate in listOf(notifications, details)) {
        try {
            context.startActivity(candidate.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: android.content.ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
}
