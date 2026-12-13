package io.nekohasekai.sagernet.coui

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.bg.SingBoxDashboard

/**
 * The sing-box dashboard: the bundled web panel in a WebView, kept from the View version (the one
 * surface COUI does not replace). Loads only while the core runs.
 */
@Composable
fun DashboardPage(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state = rememberServiceState()
    CouiPageScaffold(
        title = stringResource(R.string.menu_dashboard),
        modifier = modifier,
        onBack = onBack,
        topBarStyle = CouiTopBarStyle.Small,
        wide = isWideWindow(),
    ) { scope ->
        if (!state.connected) {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize().padding(scope.contentPadding),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) {
                io.github.suqi8.coui.kmp.basic.EmptyState(
                    title = stringResource(R.string.dashboard_stopped_title),
                    subtitle = stringResource(R.string.dashboard_stopped),
                )
            }
        } else {
            val context = androidx.compose.ui.platform.LocalContext.current
            val origin = remember { "http://127.0.0.1:${DataStore.coreBoxApiPort}" }
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(scope.contentPadding),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewClient = WebViewClient()
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        SingBoxDashboard.install()
                        loadUrl("$origin/dashboard/")
                    }
                },
                update = { it.loadUrl("$origin/dashboard/") },
            )
        }
    }
}
