package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.preference.AppInfoPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import kotlinx.coroutines.launch

/** About: the official app-info header (icon, name, version with copy), core ref and license. */
@Composable
fun AboutPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val copied = stringResource(R.string.coui_copied)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // painterResource cannot load the adaptive launcher icon; rasterize it once for the header.
    val iconBitmap = remember {
        ContextCompat.getDrawable(context, R.mipmap.ic_launcher)?.toBitmap(192, 192)?.asImageBitmap()
    }
    CouiPage(
        title = stringResource(R.string.menu_about),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
    ) {
        item(key = "app-info") {
            AppInfoPreference(
                appName = stringResource(R.string.app_name),
                appVersion = BuildConfig.VERSION_NAME,
                icon = iconBitmap?.let { bitmap ->
                    { Image(bitmap = bitmap, contentDescription = null) }
                },
                copyText = stringResource(R.string.coui_copy),
                onCopyClick = {
                    SagerNet.trySetPrimaryClip(BuildConfig.VERSION_NAME)
                    scope.launch { snackbar.showSnackbar(copied) }
                },
            )
        }
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.app_name)) }
        item(key = "info") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "core") {
                        BasicComponent(
                            title = stringResource(R.string.coui_about_core),
                            summary = BuildConfig.THRONE_CORE_REF.take(12),
                        )
                    }
                    item(key = "license") {
                        BasicComponent(
                            title = stringResource(R.string.coui_about_license),
                            summary = stringResource(R.string.coui_about_license_value),
                        )
                    }
                }
            }
        }
    }
}
