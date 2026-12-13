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
    }
}
