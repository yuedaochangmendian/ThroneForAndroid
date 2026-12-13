package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.R
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.preference.PreferenceCategory

/** About: version, core ref, and the project links. */
@Composable
fun AboutPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    CouiPage(
        title = stringResource(R.string.menu_about),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
    ) {
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.app_name)) }
        item(key = "info") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "version") {
                        BasicComponent(title = stringResource(R.string.app_name), summary = BuildConfig.VERSION_NAME)
                    }
                    item(key = "core") {
                        BasicComponent(title = "Core", summary = BuildConfig.THRONE_CORE_REF.take(12))
                    }
                    item(key = "license") {
                        BasicComponent(title = "License", summary = "GPL-3.0")
                    }
                }
            }
        }
    }
}
