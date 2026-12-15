package io.nekohasekai.sagernet.coui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.SingBoxDashboard
import io.nekohasekai.sagernet.database.DataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/**
 * The sing-box dashboard: the bundled web panel in a WebView, kept from the View version (the one
 * surface COUI does not replace). Loads only while the core runs.
 *
 * The panel is a single-page app that keeps its server list in `localStorage`; nothing seeds it, so
 * the panel came up on its own "add a server" screen (or blank). [dashboardSeedScript] writes the
 * local core into that list, which is why the panel now opens connected.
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
        val port = DataStore.coreBoxApiPort
        val contentModifier = Modifier.fillMaxSize().padding(scope.contentPadding)
        when {
            // The dashboard is served by the running core, so there is nothing to show while it is down.
            !state.connected -> DashboardMessage(
                title = stringResource(R.string.dashboard_stopped_title),
                subtitle = stringResource(R.string.dashboard_stopped),
                icon = KitIcons.Monitor,
                modifier = contentModifier,
            )
            // A negative port is the stored "off" (DataStore.apiDashboardEnabled): the core serves no API at all.
            port <= 0 -> DashboardMessage(
                title = stringResource(R.string.dashboard_off_title),
                subtitle = stringResource(R.string.dashboard_off),
                icon = KitIcons.Monitor,
                modifier = contentModifier,
            )
            else -> DashboardPanel(port = port, modifier = contentModifier)
        }
    }
}

/** The WebView, once the bundled panel is unpacked and the page has somewhere to be served from. */
@Composable
private fun DashboardPanel(port: Int, modifier: Modifier) {
    // Unpacking is ~46 files on the first open of an install: never on the main thread, and the
    // install is idempotent (a stamp keeps it a no-op afterwards).
    var installed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        withContext(Dispatchers.IO) { SingBoxDashboard.install() }
        installed = true
    }
    if (!installed) {
        DashboardMessage(
            title = stringResource(R.string.dashboard_loading),
            subtitle = "",
            icon = KitIcons.Loading,
            modifier = modifier,
        )
        return
    }
    val origin = remember(port) { "http://127.0.0.1:$port" }
    val failure = remember(origin) { mutableStateOf<DashboardFailure?>(null) }
    val current = failure.value
    if (current != null) {
        val retryable = current != DashboardFailure.WebViewUnavailable
        DashboardMessage(
            title = stringResource(R.string.dashboard_error_title),
            subtitle = when (current) {
                is DashboardFailure.Network -> current.description.ifEmpty { current.code.toString() }
                is DashboardFailure.Http -> stringResource(R.string.dashboard_http_error, current.status)
                DashboardFailure.WebViewUnavailable -> stringResource(R.string.dashboard_no_webview)
            },
            icon = KitIcons.Failed,
            modifier = modifier,
            actionText = if (retryable) stringResource(R.string.dashboard_retry) else null,
            onAction = if (retryable) {
                {
                    failure.value = null
                    installed = false
                    attempt++
                }
            } else {
                null
            },
        )
    } else {
        // A new WebView per attempt, so Retry always starts from a clean page.
        key(origin, attempt) {
            DashboardWebView(
                origin = origin,
                url = "$origin/dashboard/",
                seedScript = remember(origin) { dashboardSeedScript(port, DataStore.coreBoxApiSecret) },
                onFailure = { failure.value = it },
                modifier = modifier,
            )
        }
    }
}

/** The live WebView; [seedScript] runs on the page's own origin, so it can write its `localStorage`. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DashboardWebView(
    origin: String,
    url: String,
    seedScript: String,
    onFailure: (DashboardFailure) -> Unit,
    modifier: Modifier,
) {
    val holder = remember { WebViewHolder() }
    DisposableEffect(holder) {
        onDispose {
            holder.webView?.let { view ->
                view.stopLoading()
                view.destroy()
            }
            holder.webView = null
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val webView = try {
                WebView(ctx)
            } catch (e: Exception) {
                null
            }
            if (webView == null) {
                // No Android System WebView on the device: nothing can render the panel. Reported
                // once attached, so the factory itself never writes state during layout.
                View(ctx).also { placeholder ->
                    placeholder.post { onFailure(DashboardFailure.WebViewUnavailable) }
                }
            } else {
                holder.webView = webView
                webView.settings.javaScriptEnabled = true
                webView.settings.domStorageEnabled = true
                // A same-version reinstall keeps the old service worker and its precache, which then
                // serves stale assets and throws add-to-cache-list-conflicting-entries. The panel is
                // local and re-fetched in milliseconds, so start every page from a clean slate.
                webView.clearCache(true)
                // unregister() unregisters for the origin, and the caches API clears the precache the
                // stale worker left; both are best-effort and the reload below re-registers the new one.
                webView.evaluateJavascript(
                    "navigator.serviceWorker&&navigator.serviceWorker.getRegistrations().then(function(rs){rs.forEach(function(r){r.unregister()})});" +
                    "window.caches&&caches.keys().then(function(ks){ks.forEach(function(k){caches.delete(k)})});",
                    null,
                )
                webView.webViewClient = DashboardWebViewClient(origin, seedScript, onFailure)
                // The one load: update below is a no-op, so a recomposition never reloads the panel.
                webView.loadUrl(url)
                webView
            }
        },
        update = {},
    )
}

/** Reports main-frame failures, and seeds the panel's server list before the app settles. */
private class DashboardWebViewClient(
    private val origin: String,
    private val seedScript: String,
    private val onFailure: (DashboardFailure) -> Unit,
) : WebViewClient() {

    private var seeded = false
    private var mainFrameFailed = false

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        mainFrameFailed = false
    }

    override fun onPageFinished(view: WebView, url: String) {
        // The error page the WebView shows in place of a failed load is no page to seed.
        if (!url.startsWith(origin)) return
        // The panel sizes itself with html/body/#root { height: 100% }, which resolves to 0 in this
        // WebView (the initial containing block reports 0 to percentages while clientHeight is right),
        // so the whole app renders zero-height. Pin the chain to the real viewport in pixels and keep
        // it pinned across resizes; harmless where percentages already work.
        view.evaluateJavascript(HEIGHT_FIX_SCRIPT, null)
        if (mainFrameFailed || seeded) return
        seeded = true
        // The app has already mounted and read an empty list: seed, then reload once so it reads
        // the seeded one. The script answers `true` only when it changed the storage.
        view.evaluateJavascript(seedScript) { result ->
            if (result == "true") view.reload()
        }
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        mainFrameFailed = true
        onFailure(DashboardFailure.Network(error.errorCode, error.description?.toString().orEmpty()))
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (!request.isForMainFrame) return
        mainFrameFailed = true
        onFailure(DashboardFailure.Http(response.statusCode))
    }
}

/** Keeps the WebView reachable from the dispose effect (AndroidView gives no handle on it). */
private class WebViewHolder {
    var webView: WebView? = null
}

private sealed interface DashboardFailure {
    /** The main-frame load failed; the page may still work after the core settles. */
    data class Network(val code: Int, val description: String) : DashboardFailure

    /** The core answered, but not with the panel. */
    data class Http(val status: Int) : DashboardFailure

    /** No Android System WebView: a retry cannot help. */
    data object WebViewUnavailable : DashboardFailure
}

/**
 * The panel's own storage, as `index-*.js` uses it: every key is prefixed `sing-box-dashboard.`,
 * `servers` holds `{servers: [{id, name, url, secret}], activeId}` and `server` is the legacy
 * single-server key the app migrates from (and deletes) itself. Entries store the url without the
 * scheme (`re(e.url)`), and the panel re-adds `http://` when it connects (`k(e.url)`).
 *
 * Adds the local core when the list has no entry for its url, and picks it as active when the
 * stored one is unknown, leaving every user entry alone. Returns whether it wrote anything.
 */
/** Pins html/body/#root to the visual viewport in pixels; re-applied on resize/orientation. */
private const val HEIGHT_FIX_SCRIPT = """
(function () {
  var apply = function () {
    var h = (window.visualViewport && window.visualViewport.height) || window.innerHeight;
    if (!h) return;
    var px = h + 'px';
    document.documentElement.style.height = px;
    document.body.style.height = px;
    var root = document.getElementById('root');
    if (root) root.style.height = px;
  };
  apply();
  if (!window.__throneHeightFix) {
    window.__throneHeightFix = true;
    window.addEventListener('resize', apply);
    if (window.visualViewport) window.visualViewport.addEventListener('resize', apply);
  }
})();
"""

private fun dashboardSeedScript(port: Int, secret: String): String {
    val key = JSONObject.quote("sing-box-dashboard.servers")
    val url = JSONObject.quote("127.0.0.1:$port")
    val name = JSONObject.quote("Throne")
    val secretLiteral = JSONObject.quote(secret)
    val id = JSONObject.quote(UUID.randomUUID().toString())
    return """
        (function () {
          try {
            var key = $key, url = $url, name = $name, secret = $secretLiteral, id = $id;
            var raw = localStorage.getItem(key);
            var state = null;
            if (raw) { try { state = JSON.parse(raw); } catch (e) { state = null; } }
            if (!state || typeof state !== 'object' || Array.isArray(state)) state = {};
            var servers = Array.isArray(state.servers) ? state.servers : [];
            var normalize = function (value) {
              return String(value).trim().replace(/\/+$/, '').replace(/^http:\/\//i, '');
            };
            var local = null;
            for (var i = 0; i < servers.length; i++) {
              var server = servers[i];
              if (server && typeof server === 'object' && typeof server.url === 'string' &&
                  normalize(server.url) === url) { local = server; break; }
            }
            var changed = false;
            if (!local) {
              local = { id: id, name: name, url: url, secret: secret };
              servers.push(local);
              changed = true;
            }
            var active = typeof state.activeId === 'string' ? state.activeId : '';
            var known = false;
            for (var j = 0; j < servers.length; j++) {
              if (servers[j] && servers[j].id === active) { known = true; break; }
            }
            if (!known) { active = local.id; changed = true; }
            if (changed) {
              localStorage.setItem(key, JSON.stringify({ servers: servers, activeId: active }));
            }
            return changed;
          } catch (e) {
            return false;
          }
        })()
    """.trimIndent()
}

/** A centred COUI empty state, with a COUI action when there is something to retry. */
@Composable
private fun DashboardMessage(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (actionText != null && onAction != null) {
            EmptyState(
                title = title,
                subtitle = subtitle,
                icon = icon,
                actionText = actionText,
                onActionClick = onAction,
            )
        } else {
            EmptyState(title = title, subtitle = subtitle, icon = icon)
        }
    }
}
