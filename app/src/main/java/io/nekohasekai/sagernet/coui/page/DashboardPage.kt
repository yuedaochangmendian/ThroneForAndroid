package io.nekohasekai.sagernet.coui.page

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.nekohasekai.sagernet.bg.SingBoxDashboard
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.ui.CouiPageScaffold
import io.nekohasekai.sagernet.coui.ui.CouiTopBarStyle
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.R
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The sing-box dashboard: the bundled web panel in a WebView, served by the local core. The panel is
 * a single-page app that keeps its server list in `localStorage`, so [dashboardSeedScript] writes the
 * local core into that list; the secret is read off the main thread.
 *
 * The WebView is locked to the local dashboard origin: file/content access and script-opened
 * windows are off, and any navigation off the origin is rejected instead of being loaded.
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
        var port by remember { mutableStateOf<Int?>(null) }
        var attempt by remember { mutableIntStateOf(0) }
        // The core may move its API port when it starts (BoxInstance.buildConfig); read the saved port again
        // on every connection and retry instead of freezing the first composition's value.
        LaunchedEffect(state.connected, attempt) {
            if (state.connected) {
                port = withContext(Dispatchers.IO) { DataStore.coreBoxApiPort }
            }
        }
        val contentModifier = Modifier.fillMaxSize().padding(scope.contentPadding)
        val currentPort = port
        if (!state.connected) {
            // The dashboard is served by the running core, so there is nothing to show while it is down.
            DashboardMessage(
                title = stringResource(R.string.dashboard_stopped_title),
                subtitle = stringResource(R.string.dashboard_stopped),
                modifier = contentModifier,
            )
        } else if (currentPort == null) {
            DashboardMessage(
                title = stringResource(R.string.dashboard_loading),
                subtitle = "",
                modifier = contentModifier,
            )
        } else if (currentPort <= 0) {
            // A negative port is the stored "off" (DataStore.apiDashboardEnabled): the core serves no API at all.
            DashboardMessage(
                title = stringResource(R.string.dashboard_off_title),
                subtitle = stringResource(R.string.dashboard_off),
                modifier = contentModifier,
            )
        } else {
            DashboardPanel(
                port = currentPort,
                attempt = attempt,
                onRetry = { attempt++ },
                modifier = contentModifier,
            )
        }
    }
}

/** The WebView, once the bundled panel is unpacked, the secret loaded off-main and there is a page to serve. */
@Composable
private fun DashboardPanel(port: Int, attempt: Int, onRetry: () -> Unit, modifier: Modifier) {
    // Unpacking is ~46 files on the first open of an install: never on the main thread, and the
    // install is idempotent (a stamp keeps it a no-op afterwards). The API secret may be generated
    // on first read (and saved), so it is read on the same background pass, never in composition.
    var installed by remember { mutableStateOf(false) }
    var secret by remember { mutableStateOf<String?>(null) }
    val origin = remember(port) { "http://127.0.0.1:$port" }
    val failure = remember(origin) { mutableStateOf<DashboardFailure?>(null) }
    LaunchedEffect(attempt, port) {
        installed = false
        failure.value = null
        val loaded = withContext(Dispatchers.IO) {
            SingBoxDashboard.install()
            DataStore.coreBoxApiSecret
        }
        secret = loaded
        installed = true
    }
    val currentSecret = secret
    if (!installed || currentSecret == null) {
        DashboardMessage(
            title = stringResource(R.string.dashboard_loading),
            subtitle = "",
            modifier = modifier,
        )
        return
    }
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
            modifier = modifier,
            actionText = if (retryable) stringResource(R.string.dashboard_retry) else null,
            onAction = if (retryable) {
                {
                    failure.value = null
                    installed = false
                    onRetry()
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
                port = port,
                url = "$origin/dashboard/",
                seedScript = remember(origin, currentSecret) { dashboardSeedScript(port, currentSecret) },
                onFailure = { failure.value = it },
                modifier = modifier,
            )
        }
    }
}

/** The live WebView; [seedScript] runs on the page's own origin, so it can write its `localStorage`. */
@SuppressLint("SetJavaScriptEnabled")
@Suppress("DEPRECATION")
@Composable
private fun DashboardWebView(
    origin: String,
    port: Int,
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
                webView.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    allowFileAccessFromFileURLs = false
                    allowUniversalAccessFromFileURLs = false
                }
                // A same-version reinstall keeps the old service worker and its precache, which then
                // serves stale assets and throws add-to-cache-list-conflicting-entries. The panel is
                // local and re-fetched in milliseconds, so clear the HTTP cache now and let the
                // client below unregister the worker and drop the caches on the real origin.
                webView.clearCache(true)
                webView.webViewClient = DashboardWebViewClient(origin, port, seedScript, onFailure)
                // The one load: update below is a no-op, so a recomposition never reloads the panel.
                var loaded = true
                try {
                    webView.loadUrl(url)
                } catch (e: Exception) {
                    loaded = false
                    holder.webView = null
                    runCatching { webView.destroy() }
                }
                if (loaded) {
                    webView
                } else {
                    View(ctx).also { placeholder ->
                        placeholder.post { onFailure(DashboardFailure.Network(-1, "loadUrl failed")) }
                    }
                }
            }
        },
        update = {},
    )
}

/** Reports main-frame failures, restricts navigation to the local origin, prepares the sw/cache and seeds. */
private class DashboardWebViewClient(
    private val origin: String,
    private val port: Int,
    private val seedScript: String,
    private val onFailure: (DashboardFailure) -> Unit,
) : WebViewClient() {

    private var prepared = false
    private var seeded = false
    private var mainFrameFailed = false

    /** Only the local dashboard origin may load in this WebView; everything else is refused. */
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
        !isLocal(request.url?.toString().orEmpty())

    private fun isLocal(url: String): Boolean {
        if (url.isEmpty()) return false
        val uri = Uri.parse(url)
        return uri.scheme.equals("http", ignoreCase = true) && uri.host == "127.0.0.1" && uri.port == port
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        if (isLocal(url)) mainFrameFailed = false
    }

    override fun onPageFinished(view: WebView, url: String) {
        // The error page the WebView shows in place of a failed load is no page to seed.
        if (!isLocal(url)) return
        // The panel sizes itself with html/body/#root { height: 100% }, which resolves to 0 in this
        // WebView (the initial containing block reports 0 to percentages while clientHeight is right),
        // so the whole app renders zero-height. Pin the chain to the real viewport in pixels and keep
        // it pinned across resizes; harmless where percentages already work.
        evaluate(view, HEIGHT_FIX_SCRIPT, null)
        if (mainFrameFailed) return
        if (!prepared) {
            prepared = true
            // The cleanup needs the page's real origin (about:blank has no service workers/caches for
            // this origin). The script waits for unregister/caches.delete and reloads the page itself,
            // so the reload cannot race the asynchronous cleanup.
            try {
                view.evaluateJavascript(CLEANUP_SCRIPT, null)
            } catch (_: Exception) {
                reloadSafely(view)
            }
            return
        }
        if (seeded) return
        seeded = true
        // The app has already mounted and read an empty list: seed, then reload once so it reads
        // the seeded one. The script answers `true` only when it changed the storage.
        evaluate(view, seedScript) { result ->
            if (result == "true") reloadSafely(view)
        }
    }

    private fun evaluate(view: WebView, script: String, callback: ((String?) -> Unit)?) {
        try {
            if (callback != null) {
                view.evaluateJavascript(script) { value -> callback(value) }
            } else {
                view.evaluateJavascript(script, null)
            }
        } catch (_: Exception) {
            callback?.invoke(null)
        }
    }

    private fun reloadSafely(view: WebView) {
        try {
            view.reload()
        } catch (_: Exception) {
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

/**
 * Runs on the local page origin after the first load: unregisters the stale service worker, drops the
 * precache the previous install left, then reloads once cleanup settled, so the next load fetches the
 * new assets cleanly and the reload cannot race the asynchronous cleanup.
 */
private const val CLEANUP_SCRIPT = """
(function () {
  var reloaded = false;
  function done() {
    if (reloaded) return;
    reloaded = true;
    try { location.reload(); } catch (e) {}
  }
  try {
    var tasks = [];
    if (navigator.serviceWorker) {
      tasks.push(navigator.serviceWorker.getRegistrations().then(function (rs) {
        rs.forEach(function (r) { r.unregister(); });
      }).catch(function () {}));
    }
    if (window.caches) {
      tasks.push(caches.keys().then(function (ks) {
        ks.forEach(function (k) { caches.delete(k); });
      }).catch(function () {}));
    }
    if (window.Promise && tasks.length) {
      Promise.all(tasks).then(done, done);
    } else {
      done();
    }
    setTimeout(done, 1500);
  } catch (e) {
    done();
  }
})();
"""

/**
 * The panel's own storage, as `index-*.js` uses it: every key is prefixed `sing-box-dashboard.`,
 * `servers` holds `{servers: [{id, name, url, secret}], activeId}` and `server` is the legacy
 * single-server key the app migrates from (and deletes) itself. Entries store the url without the
 * scheme (`re(e.url)`), and the panel re-adds `http://` when it connects (`k(e.url)`).
 *
 * Finds the entry for the local core's url: refreshes its secret in place (so an old secret or a
 * duplicate append never lingers), removes duplicate entries for the same url, or adds one when
 * absent; picks it as active when the stored activeId is unknown. Returns whether it wrote.
 */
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
            } else {
              if (typeof local.id !== 'string' || !local.id) { local.id = id; changed = true; }
              if (local.secret !== secret) { local.secret = secret; changed = true; }
              for (var k = servers.length - 1; k >= 0; k--) {
                var other = servers[k];
                if (other !== local && other && typeof other === 'object' &&
                    typeof other.url === 'string' && normalize(other.url) === url) {
                  servers.splice(k, 1);
                  changed = true;
                }
              }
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
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (actionText != null && onAction != null) {
            EmptyState(
                title = title,
                subtitle = subtitle,
                actionText = actionText,
                onActionClick = onAction,
            )
        } else {
            EmptyState(title = title, subtitle = subtitle)
        }
    }
}
