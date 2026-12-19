package io.nekohasekai.sagernet.coui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.nav.core.NavController
import io.github.suqi8.coui.kmp.nav.core.NavDisplay
import io.github.suqi8.coui.kmp.nav.core.rememberNavController
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.coui.page.AboutPage
import io.nekohasekai.sagernet.coui.page.AddSubscriptionDialog
import io.nekohasekai.sagernet.coui.page.AppearancePage
import io.nekohasekai.sagernet.coui.page.AppPickerPage
import io.nekohasekai.sagernet.coui.page.BackupPage
import io.nekohasekai.sagernet.coui.page.CoreGroupsPage
import io.nekohasekai.sagernet.coui.page.DashboardPage
import io.nekohasekai.sagernet.coui.page.DiagnosticsPage
import io.nekohasekai.sagernet.coui.page.GraphsPage
import io.nekohasekai.sagernet.coui.page.GroupEditPage
import io.nekohasekai.sagernet.coui.page.ImportUrlDialog
import io.nekohasekai.sagernet.coui.page.JsonEditPage
import io.nekohasekai.sagernet.coui.page.LogsPage
import io.nekohasekai.sagernet.coui.page.PerAppPage
import io.nekohasekai.sagernet.coui.page.ProfileSelectPage
import io.nekohasekai.sagernet.coui.page.ProtocolEditorPage
import io.nekohasekai.sagernet.coui.page.RawJsonEditorPage
import io.nekohasekai.sagernet.coui.page.RootPage
import io.nekohasekai.sagernet.coui.page.RouteDrafts
import io.nekohasekai.sagernet.coui.page.RouteEditPage
import io.nekohasekai.sagernet.coui.page.RouteProfilesPage
import io.nekohasekai.sagernet.coui.page.RouteRuleEditPage
import io.nekohasekai.sagernet.coui.page.RouteTesterPage
import io.nekohasekai.sagernet.coui.page.ScannerPage
import io.nekohasekai.sagernet.coui.page.SettingsTarget
import io.nekohasekai.sagernet.coui.page.TestPanelPage
import io.nekohasekai.sagernet.coui.page.ToolTarget
import io.nekohasekai.sagernet.coui.page.UpdatePage
import io.nekohasekai.sagernet.coui.page.WebDavPage
import io.nekohasekai.sagernet.coui.page.XmlSettingsPage
import io.nekohasekai.sagernet.coui.state.BackupCoordinator
import io.nekohasekai.sagernet.coui.state.CouiAppearance
import io.nekohasekai.sagernet.coui.state.ProtocolBindings
import io.nekohasekai.sagernet.coui.state.rememberCouiBlurEnabled
import io.nekohasekai.sagernet.coui.state.rememberCouiSchemeMode
import io.nekohasekai.sagernet.coui.state.ServiceBridge
import io.nekohasekai.sagernet.coui.state.SettingRow
import io.nekohasekai.sagernet.coui.state.SettingsBehavior
import io.nekohasekai.sagernet.coui.state.UnsupportedProfileCleanupDialogs
import io.nekohasekai.sagernet.coui.state.UnsupportedProfileCleanupFlow
import io.nekohasekai.sagernet.coui.ui.AddSubscriptionLinkDialog
import io.nekohasekai.sagernet.coui.ui.CouiChoiceDialog
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiFirstStart
import io.nekohasekai.sagernet.coui.ui.CouiOverlayDialog
import io.nekohasekai.sagernet.coui.ui.FirstConnectDialog
import io.nekohasekai.sagernet.coui.ui.LocalCouiBlurEnabled
import io.nekohasekai.sagernet.coui.ui.LocalPageBackdrop
import io.nekohasekai.sagernet.coui.ui.RouteRemoteImportDialog
import io.nekohasekai.sagernet.coui.ui.UrlImportChoiceDialog
import io.nekohasekai.sagernet.coui.ui.rememberMaterialBackdropProvider
import io.nekohasekai.sagernet.coui.ui.rememberPageBackdrop
import io.nekohasekai.sagernet.coui.ui.rememberPopupMaterialBlur
import io.nekohasekai.sagernet.coui.ui.ServiceChecksPage
import io.nekohasekai.sagernet.coui.ui.SubscriptionQueueStore
import io.nekohasekai.sagernet.coui.ui.SubscriptionReportOverlay
import io.nekohasekai.sagernet.database.backup.BackupEntry
import io.nekohasekai.sagernet.database.backup.BackupExport
import io.nekohasekai.sagernet.database.backup.BackupRestore
import io.nekohasekai.sagernet.database.backup.ThrBackup
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.database.SendHwid
import io.nekohasekai.sagernet.database.SettingsMapper
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.group.RemoteRouteUpdater
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.outbound.`import`.ProfileImport
import io.nekohasekai.sagernet.outbound.`import`.ReportAction
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.route.RouteProfile
import io.nekohasekai.sagernet.route.RouteShare
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.ui.BackupFragment
import io.nekohasekai.sagernet.ui.MessageStore
import io.nekohasekai.sagernet.ui.profiles.GroupFields
import io.nekohasekai.sagernet.ui.SaveDocument
import io.nekohasekai.sagernet.ui.SubscribeFlows
import io.nekohasekai.sagernet.ui.route.RouteImports
import io.nekohasekai.sagernet.ui.VpnRequestActivity
import io.nekohasekai.sagernet.ui.WifiPermissionFlow
import io.nekohasekai.sagernet.utils.AlwaysOnVpn
import io.nekohasekai.sagernet.utils.AppShortcuts
import io.nekohasekai.sagernet.utils.BatteryOptimizations
import io.nekohasekai.sagernet.utils.OemBackground
import io.nekohasekai.sagernet.utils.PlatformNotifications
import io.nekohasekai.sagernet.utils.WifiStateAccess
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The single Compose activity: COUITheme + coui-nav over the existing core. The View fragments are gone;
 * the system-facing activities (VPN consent / sign-in, the Sora JSON editor, shortcuts) stay as they are.
 */
class MainActivity : FragmentActivity() {

    private val vpnConnect = registerForActivityResult(VpnRequestActivity.StartService()) { denied ->
        if (denied) {
            vpnDenied = true
            showMessage(getString(R.string.vpn_permission_denied))
        } else {
            vpnDenied = false
        }
    }

    /** Activity-level messages shown through the root snackbar host (no page owns them). */
    private var pendingSnackbar by mutableStateOf<String?>(null)

    private fun showMessage(message: String) {
        if (isFinishing || isDestroyed) return
        pendingSnackbar = message
    }

    /** The last VPN consent was denied: the home page keeps a retryable TopTips until dismissed or granted. */
    private var vpnDenied by mutableStateOf(false)

    /** The first-connect informed consent (OverlaySecurityDialog); "don't remind" persists in first_start prefs. */
    private var pendingFirstConnect by mutableStateOf(false)

    /** A profile link opened from outside, awaiting the import confirmation: display name to the link. */
    private var pendingProfileImport by mutableStateOf<Pair<String, String>?>(null)

    /** An external SEND/VIEW payload (text, file(s) or link) awaiting the confirmation preview. */
    private var pendingExternalImport by mutableStateOf<ExternalImportDraft?>(null)

    private data class ExternalImportDraft(
        val kind: String,
        val values: List<String>,
        val summary: String,
    )

    /** An externally opened backup URI; it is parsed off the main thread and confirmed on the Backup page. */
    private var pendingBackupUri by mutableStateOf<Uri?>(null)
    private var pendingBackupLoaded by mutableStateOf<BackupRestore.Loaded?>(null)
    private var backupBusy by mutableStateOf(false)
    private var backupBusyText by mutableStateOf<String?>(null)
    private var backupRestoreInProgress = false
    private var backupCreateInProgress = false
    private var backupResultMessage by mutableStateOf<String?>(null)
    private var backupResultRestart by mutableStateOf(false)
    private var pendingOpenBackup by mutableStateOf(false)

    /** The notification's switch action opened the picker: picking a profile leaves the app again. */
    private var pendingSwitchFinish = false

    /** A subscription-defined popup report awaiting the user; app-scoped so page changes never swallow it. */
    private var pendingSubscriptionReport by mutableStateOf<SubscriptionReportUi?>(null)
    private var subscriptionReloadPrompt by mutableStateOf(false)

    private data class SubscriptionReportUi(
        val title: String,
        val text: String,
        val actions: List<ReportAction>,
    )

    /** A navigation intent that arrived before the first composition. */
    private var pendingNavigation: Intent? = null

    private val backupCreate = registerForActivityResult(SaveDocument("application/octet-stream")) { uri ->
        if (uri != null) createBackupTo(uri)
    }

    /** The SAF picker of the one-time unsupported-profile cleanup's automatic backup. */
    private val unsupportedCleanupSave = registerForActivityResult(SaveDocument("application/octet-stream")) { uri ->
        UnsupportedProfileCleanupFlow.onBackupSaved(uri)
    }

    private val backupRestore = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) requestBackupRestore(uri, navigate = false)
    }

    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) SubscribeFlows.importUris(this, listOf(uri))
    }

    private var pendingImportUrl by mutableStateOf(false)

    private lateinit var wifiFlow: WifiPermissionFlow
    private lateinit var firstStart: CouiFirstStart

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MessageStore.setCurrentActivity(this)
        SubscribeFlows.ui = importUi
        ServiceBridge.install()
        CouiAppearance.install()
        restoreInstance(savedInstanceState)

        wifiFlow = WifiPermissionFlow(this)
        wifiFlow.ui = object : WifiPermissionFlow.Ui {
            override fun explain(
                message: Int,
                positive: Int,
                onContinue: () -> Unit,
                onDismiss: () -> Unit,
            ) {
                pendingWifiPermission = PendingWifiPermission(message, positive, onContinue, onDismiss)
            }
        }
        firstStart = CouiFirstStart(this) { showMessage(it) }
        firstStart.restorePrompt(savedInstanceState)

        // Subscription refresh reports belong to the app, not to one page: the store queues them even while
        // the activity is stopped, and this collector drains the queue once the UI is started again.
        SubscriptionQueueStore.install()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SubscriptionQueueStore.uiReports.collect { reports ->
                    val report = reports.firstOrNull() ?: return@collect
                    try {
                        handleSubscriptionReport(report)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logs.w(e)
                    }
                    SubscriptionQueueStore.consumeReport(report)
                }
            }
        }

        setContent {
            val mode = rememberCouiSchemeMode()
            val blur = rememberCouiBlurEnabled()
            val darkStyle by CouiAppearance.darkStyle.collectAsStateWithLifecycle()
            val controller = remember(mode, darkStyle) { ThemeController(mode, darkStyle = darkStyle) }
            // Reading the boolean through derivedStateOf avoids a per-frame recomposition while the
            // IME animates; the backdrop recording and RuntimeShader effects are dropped only while
            // the keyboard is up, which keeps the IME slide smooth on pages with heavy blur.
            val density = LocalDensity.current
            val imeInsets = WindowInsets.ime
            val imeVisible by remember(density, imeInsets) {
                derivedStateOf { imeInsets.getBottom(density) > 0 }
            }
            val effectiveBlur = blur && !imeVisible
            COUITheme(controller = controller) {
                // Compose resolves ColorSchemeMode.System via isSystemInDarkTheme(), which updates on
                // configuration changes even with configChanges="uiMode". Sync the system bar icons with
                // the resolved COUI scheme (forced light/dark, battery saver, system switch alike).
                val composeView = LocalView.current
                val isDark = COUITheme.colorScheme.isDark
                SideEffect {
                    WindowCompat.getInsetsController(this@MainActivity.window, composeView).apply {
                        isAppearanceLightStatusBars = !isDark
                        isAppearanceLightNavigationBars = !isDark
                    }
                }
                CompositionLocalProvider(
                    LocalCouiBlurEnabled provides effectiveBlur,
                    // COUI 2.2.0's RuntimeShader material effects (edge light, caustics, shadows) follow
                    // the same appearance switch as the blur, so turning 材质模糊 off also drops them.
                    LocalCOUIMaterialEffectEnabled provides effectiveBlur,
                ) {
                    AppShell()
                }
            }
        }

        if (savedInstanceState == null) {
            firstStart.start()
            UnsupportedProfileCleanupFlow.start()
            intent?.let {
                handleImportIntent(it)
                handleNavigationIntent(it)
            }
            if (intent?.getBooleanExtra(PlatformNotifications.EXTRA_WIFI_PERMISSION, false) == true) {
                wifiFlow.run()
            }
            runOnDefaultDispatcher { AppShortcuts.publish(applicationContext) }
        } else {
            // A confirmed restore was interrupted by rotation? The pending URI is still saved and
            // gets parsed again; a dialog that was already showing is restored from the bundle.
            pendingBackupUri?.let { uri ->
                pendingBackupUri = null
                requestBackupRestore(uri, navigate = false)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PENDING_IMPORT_URL, pendingImportUrl)
        outState.putBoolean(KEY_PENDING_FIRST_CONNECT, pendingFirstConnect)
        outState.putBoolean(KEY_PENDING_PICK_TYPE, pendingPickType)
        outState.putBoolean(KEY_PENDING_ADD_SUBSCRIPTION, pendingAddSubscription)
        outState.putBoolean(KEY_PENDING_SWITCH_FINISH, pendingSwitchFinish)
        outState.putBoolean(KEY_PENDING_OPEN_BACKUP, pendingOpenBackup)
        pendingProtocolEdit?.let {
            outState.putLong(KEY_PROTOCOL_ID, it.first)
            outState.putString(KEY_PROTOCOL_TYPE, it.second)
        }
        pendingRawJsonEdit?.let {
            outState.putLong(KEY_RAW_ID, it.first)
            outState.putString(KEY_RAW_TYPE, it.second)
        }
        pendingProfileImport?.let {
            outState.putString(KEY_PROFILE_NAME, it.first)
            outState.putString(KEY_PROFILE_LINK, it.second)
        }
        pendingExternalImport?.let {
            outState.putString(KEY_EXTERNAL_KIND, it.kind)
            outState.putString(KEY_EXTERNAL_SUMMARY, it.summary)
            // Large shared text would exceed the Binder transaction limit if put in the saved-state Bundle.
            if (it.values.sumOf { value -> value.length } > MAX_PERSISTED_EXTERNAL_CHARS) {
                runCatching { writeExternalValues(it.values) }.getOrNull()?.let { path ->
                    outState.putString(KEY_EXTERNAL_VALUES_FILE, path)
                }
            } else {
                outState.putStringArrayList(KEY_EXTERNAL_VALUES, ArrayList(it.values))
            }
        }
        pendingBackupUri?.let { outState.putString(KEY_PENDING_BACKUP_URI, it.toString()) }
        backupResultMessage?.let { outState.putString(KEY_BACKUP_RESULT, it) }
        outState.putBoolean(KEY_BACKUP_RESULT_RESTART, backupResultRestart)
        pendingSubscriptionReport?.let { report ->
            outState.putString(KEY_SUBSCRIPTION_REPORT_TITLE, report.title)
            outState.putString(KEY_SUBSCRIPTION_REPORT_TEXT, report.text)
            outState.putString(KEY_SUBSCRIPTION_REPORT_ACTIONS, ReportAction.toJson(report.actions))
        }
        outState.putBoolean(KEY_SUBSCRIPTION_RELOAD_PROMPT, subscriptionReloadPrompt)
        pendingNavigation?.let { outState.putParcelable(KEY_PENDING_NAVIGATION, it) }
        firstStart.savePrompt(outState)
    }

    private fun restoreInstance(state: Bundle?) {
        if (state == null) return
        pendingImportUrl = state.getBoolean(KEY_PENDING_IMPORT_URL, false)
        pendingFirstConnect = state.getBoolean(KEY_PENDING_FIRST_CONNECT, false)
        pendingPickType = state.getBoolean(KEY_PENDING_PICK_TYPE, false)
        pendingAddSubscription = state.getBoolean(KEY_PENDING_ADD_SUBSCRIPTION, false)
        pendingSwitchFinish = state.getBoolean(KEY_PENDING_SWITCH_FINISH, false)
        pendingOpenBackup = state.getBoolean(KEY_PENDING_OPEN_BACKUP, false)
        if (state.containsKey(KEY_PROTOCOL_TYPE)) {
            pendingProtocolEdit = state.getLong(KEY_PROTOCOL_ID) to (state.getString(KEY_PROTOCOL_TYPE) ?: "")
        }
        if (state.containsKey(KEY_RAW_TYPE)) {
            pendingRawJsonEdit = state.getLong(KEY_RAW_ID) to (state.getString(KEY_RAW_TYPE) ?: "")
        }
        state.getString(KEY_PROFILE_NAME)?.let { name ->
            state.getString(KEY_PROFILE_LINK)?.let { link ->
                pendingProfileImport = name to link
            }
        }
        state.getString(KEY_EXTERNAL_KIND)?.let { kind ->
            val values = state.getStringArrayList(KEY_EXTERNAL_VALUES)
                ?: state.getString(KEY_EXTERNAL_VALUES_FILE)?.let { path ->
                    readExternalValues(path)?.also { runCatching { File(path).delete() } }
                }
            val summary = state.getString(KEY_EXTERNAL_SUMMARY).orEmpty()
            if (!values.isNullOrEmpty()) pendingExternalImport = ExternalImportDraft(kind, values, summary)
        }
        pendingBackupUri = state.getString(KEY_PENDING_BACKUP_URI)?.let { runCatching { Uri.parse(it) }.getOrNull() }
        backupResultMessage = state.getString(KEY_BACKUP_RESULT)
        backupResultRestart = state.getBoolean(KEY_BACKUP_RESULT_RESTART, false)
        state.getString(KEY_SUBSCRIPTION_REPORT_TITLE)?.let { title ->
            pendingSubscriptionReport = SubscriptionReportUi(
                title = title,
                text = state.getString(KEY_SUBSCRIPTION_REPORT_TEXT).orEmpty(),
                actions = ReportAction.fromJson(state.getString(KEY_SUBSCRIPTION_REPORT_ACTIONS)),
            )
        }
        subscriptionReloadPrompt = state.getBoolean(KEY_SUBSCRIPTION_RELOAD_PROMPT, false)
        @Suppress("DEPRECATION")
        pendingNavigation = state.getParcelable(KEY_PENDING_NAVIGATION)
    }

    override fun onDestroy() {
        if (SubscribeFlows.ui === importUi) SubscribeFlows.ui = null
        if (!isChangingConfigurations || !backupBusy) {
            // A parsed-but-unconfirmed backup owns a temporary database; drop it. The URI itself is
            // in the saved state, so rotation re-parses it for the still-open confirmation dialog.
            pendingBackupLoaded?.discard()
            pendingBackupLoaded = null
        }
        super.onDestroy()
    }

    /** The nav controller of the current composition, for the activity-level flows (first start, imports). */
    private var pendingNav: NavController? = null

    private var pendingAddSubscription by mutableStateOf(false)

    private data class PendingUrlImport(val url: String, val gid: Long)
    private data class PendingRouteImport(val profile: RouteProfile, val title: String, val message: String)
    private data class PendingRemoteRouteImport(val entries: List<RouteShare.RemoteEntry>)
    private data class PendingWifiPermission(
        val messageRes: Int,
        val positiveRes: Int,
        val onContinue: () -> Unit,
        val onDismiss: () -> Unit,
    )

    private var pendingUrlImport by mutableStateOf<PendingUrlImport?>(null)
    private var pendingAddSubscriptionLink by mutableStateOf<Pair<String, String>?>(null)
    private var pendingRouteImport by mutableStateOf<PendingRouteImport?>(null)
    private var pendingRemoteRouteImport by mutableStateOf<PendingRemoteRouteImport?>(null)
    private var pendingAlert by mutableStateOf<Pair<Int, String>?>(null)
    private var pendingWifiPermission by mutableStateOf<PendingWifiPermission?>(null)
    private var pendingVpnConsentUnavailable by mutableStateOf(false)

    private val importUi = object : SubscribeFlows.Ui {
        override fun showUrlImport(url: String, gid: Long) {
            pendingUrlImport = PendingUrlImport(url, gid)
        }

        override fun showAddSubscription(url: String, name: String) {
            pendingAddSubscriptionLink = url to name
        }

        override fun showRouteImport(link: String) {
            beginRouteImport(link)
        }

        override fun showMessage(titleRes: Int, message: String) {
            pendingAlert = titleRes to message
        }

        override fun notify(message: CharSequence) {
            showMessage(message.toString())
        }
    }

    private fun beginRouteImport(link: String) {
        if (RouteImports.isRemoteRouteLink(link)) {
            val entries = runCatching { RouteShare.fromRemoteRoutesLink(link) }.getOrNull()
            if (entries.isNullOrEmpty()) {
                pendingAlert = R.string.route_remote_add_title to getString(R.string.route_remote_invalid)
            } else {
                pendingRemoteRouteImport = PendingRemoteRouteImport(entries)
            }
            return
        }
        lifecycleScope.launch {
            val imported = try {
                RouteImports.parse(link)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pendingAlert = R.string.route_import_title to
                    getString(R.string.route_import_parse_failed, e.readableMessage)
                return@launch
            }
            val profile = imported.profile
            if (profile == null) {
                pendingAlert = R.string.route_import_title to
                    getString(R.string.route_import_parse_failed, imported.fatal)
                return@launch
            }
            profile.name = RouteImports.nameOf(this@MainActivity, profile)
            val prompt = RouteImports.withDnsNote(
                this@MainActivity,
                getString(R.string.route_import_prompt, profile.name),
                profile,
            )
            val message = RouteImports.withNotes(this@MainActivity, prompt, imported.warnings)
            pendingRouteImport = PendingRouteImport(
                profile = profile,
                title = getString(R.string.route_import_title),
                message = message,
            )
        }
    }

    @Composable
    private fun AppShell() {
        val nav = rememberNavController<Route>(Route.Home)
        pendingNav = nav
        // A navigation intent that arrived before the first composition (cold start from a notification).
        LaunchedEffect(nav) {
            pendingNavigation?.let {
                pendingNavigation = null
                handleNavigationIntent(it)
            }
        }
        LaunchedEffect(nav, pendingOpenBackup) {
            if (pendingOpenBackup) {
                pendingOpenBackup = false
                nav.pushUnique(Route.Backup)
            }
        }
        // A connection started elsewhere (notification, tile, widget) clears the denied notice too.
        val serviceState by ServiceBridge.state.collectAsStateWithLifecycle()
        LaunchedEffect(serviceState) {
            if (serviceState == BaseService.State.Connected) vpnDenied = false
        }
        val rootSnackbar = remember { SnackbarHostState() }
        LaunchedEffect(pendingSnackbar) {
            val message = pendingSnackbar ?: return@LaunchedEffect
            pendingSnackbar = null
            rootSnackbar.showSnackbar(message)
        }
        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    rootSnackbar,
                    modifier = Modifier.navigationBarsPadding(),
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { _ ->
        // The root page records the whole shell so root-level dialogs/overlays can blur it. They are
        // siblings of the recording box below, never inside it (no self-sampling).
        val backdrop = rememberPageBackdrop()
        val materialBackdrop = rememberMaterialBackdropProvider(backdrop)
        val popupBlur = rememberPopupMaterialBlur(backdrop)
        val importClipboard: () -> Unit = {
            val clip = SagerNet.clipboard.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
            if (!clip.isNullOrBlank()) SubscribeFlows.importText(this@MainActivity, clip)
        }
        Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalPageBackdrop provides backdrop,
            LocalPopupMaterialBlur provides popupBlur,
            LocalMaterialBackdrop provides materialBackdrop,
        ) {
        if (pendingImportUrl) {
            ImportUrlDialog(
                onDismiss = { pendingImportUrl = false },
                onConfirm = { url -> pendingImportUrl = false; SubscribeFlows.importText(this@MainActivity, url) },
            )
        }
        val urlImport = pendingUrlImport
        if (urlImport != null) {
            UrlImportChoiceDialog(
                url = urlImport.url,
                onAddProfiles = {
                    pendingUrlImport = null
                    SubscribeFlows.importUrlToGroup(this@MainActivity, urlImport.url, urlImport.gid)
                },
                onNewGroup = {
                    pendingUrlImport = null
                    SubscribeFlows.subscribeNewGroup(
                        this@MainActivity,
                        urlImport.url,
                        Uri.parse(urlImport.url).host.orEmpty(),
                        true,
                    )
                },
                onHttpProxy = {
                    pendingUrlImport = null
                    SubscribeFlows.importUrlAsProfile(this@MainActivity, urlImport.url, urlImport.gid)
                },
                onDismiss = { pendingUrlImport = null },
            )
        }
        val addLink = pendingAddSubscriptionLink
        if (addLink != null) {
            AddSubscriptionLinkDialog(
                url = addLink.first,
                name = addLink.second,
                onConfirm = { autoUpdate ->
                    pendingAddSubscriptionLink = null
                    SubscribeFlows.subscribeNewGroup(this@MainActivity, addLink.first, addLink.second, autoUpdate)
                },
                onDismiss = { pendingAddSubscriptionLink = null },
            )
        }
        val routeImport = pendingRouteImport
        if (routeImport != null) {
            CouiConfirmDialog(
                show = true,
                title = routeImport.title,
                summary = routeImport.message,
                confirmText = stringResource(R.string.yes),
                cancelText = stringResource(R.string.no),
                onConfirm = {
                    pendingRouteImport = null
                    lifecycleScope.launch {
                        try {
                            withContext(Dispatchers.IO) { RouteManager.save(routeImport.profile) }
                            showMessage(getString(R.string.route_imported, routeImport.profile.name))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            showMessage(e.readableMessage)
                        }
                    }
                },
                onDismiss = { pendingRouteImport = null },
            )
        }
        val remoteRoute = pendingRemoteRouteImport
        if (remoteRoute != null) {
            val summary = buildString {
                append(getString(R.string.route_remote_add_prompt))
                append("\n\n")
                append(remoteRoute.entries.mapIndexed { index, entry -> "${index + 1}. ${entry.name}\n${entry.url}" }.joinToString("\n\n"))
            }
            RouteRemoteImportDialog(
                summary = summary,
                onConfirm = { autoUpdate ->
                    pendingRemoteRouteImport = null
                    lifecycleScope.launch {
                        try {
                            val ids = withContext(Dispatchers.IO) {
                                RemoteRouteUpdater.addRemote(remoteRoute.entries, autoUpdate)
                            }
                            showMessage(resources.getQuantityString(R.plurals.route_remote_added, ids.size, ids.size))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            showMessage(e.readableMessage)
                        }
                    }
                },
                onDismiss = { pendingRemoteRouteImport = null },
            )
        }
        val alert = pendingAlert
        if (alert != null) {
            CouiConfirmDialog(
                show = true,
                title = stringResource(alert.first),
                summary = alert.second,
                confirmText = stringResource(android.R.string.ok),
                cancelText = null,
                onConfirm = { pendingAlert = null },
                onDismiss = { pendingAlert = null },
            )
        }
        val wifiPrompt = pendingWifiPermission
        if (wifiPrompt != null) {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.wifi_permission_title),
                summary = stringResource(wifiPrompt.messageRes),
                confirmText = stringResource(wifiPrompt.positiveRes),
                cancelText = stringResource(R.string.not_now),
                onConfirm = {
                    pendingWifiPermission = null
                    wifiPrompt.onContinue()
                },
                onDismiss = {
                    pendingWifiPermission = null
                    wifiPrompt.onDismiss()
                },
            )
        }
        if (pendingVpnConsentUnavailable) {
            CouiOverlayDialog(
                title = stringResource(R.string.vpn_dialog_missing_title),
                summary = stringResource(R.string.vpn_dialog_missing_message, packageName),
                onDismissRequest = { pendingVpnConsentUnavailable = false },
            ) {
                DialogButtonBar(
                    negative = DialogButtonBarAction(
                        text = stringResource(android.R.string.cancel),
                        onClick = { pendingVpnConsentUnavailable = false },
                    ),
                    neutral = DialogButtonBarAction(
                        text = stringResource(R.string.vpn_dialog_copy_command),
                        onClick = {
                            SagerNet.trySetPrimaryClip(
                                "adb shell appops set $packageName ACTIVATE_VPN allow"
                            )
                            pendingVpnConsentUnavailable = false
                        },
                    ),
                    positive = DialogButtonBarAction(
                        text = stringResource(R.string.vpn_dialog_use_proxy),
                        recommended = true,
                        onClick = {
                            pendingVpnConsentUnavailable = false
                            DataStore.serviceMode = Key.MODE_PROXY
                            SagerNet.startService()
                        },
                    ),
                )
            }
        }
        val pe = pendingProtocolEdit
        if (pe != null) {
            LaunchedEffect(pe) {
                pendingProtocolEdit = null
                nav.pushUnique(Route.ProtocolEditCompose(pe.first, pe.second))
            }
        }
        val re = pendingRawJsonEdit
        if (re != null) {
            LaunchedEffect(re) {
                pendingRawJsonEdit = null
                nav.pushUnique(Route.RawJsonEdit(re.first, re.second))
            }
        }
        if (pendingPickType) {
            val types = ProtocolBindings.supportedTypes
            CouiChoiceDialog(
                show = true,
                title = getString(R.string.add_profile),
                items = types.map { type ->
                    ProtocolBindings.labelRes(type).takeIf { it != 0 }?.let { getString(it) } ?: ProtocolBindings.label(type)
                },
                onPick = { i ->
                    pendingPickType = false
                    navigateProfileEditor(nav, 0L, types.getOrElse(i) { "" })
                },
                onDismiss = { pendingPickType = false },
            )
        }
        if (pendingAddSubscription) {
            AddSubscriptionDialog(
                onDismiss = { pendingAddSubscription = false },
                onConfirm = { url, name, autoUpdate ->
                    pendingAddSubscription = false
                    runOnDefaultDispatcher {
                        try {
                            val gid = SubscriptionClient.subscribeUrl(url, name, autoUpdate)
                            if (gid > 0) GroupRepo.setCurrent(gid)
                        } catch (e: Exception) {
                            Logs.w(e)
                        }
                    }
                },
            )
        }
        if (pendingFirstConnect) {
            FirstConnectDialog(
                onConfirm = { dontRemind ->
                    // "Don't ask me again" is the checkbox's whole meaning: without it the prompt
                    // returns on the next connect, with it the consent is remembered for good.
                    if (dontRemind) {
                        getSharedPreferences("first_start", MODE_PRIVATE).edit()
                            .putBoolean("connect_consent_shown", true).apply()
                    }
                    pendingFirstConnect = false
                    startAfterConsent()
                },
                onCancel = { pendingFirstConnect = false },
            )
        }
        when (firstStart.prompt) {
            CouiFirstStart.Prompt.NOTIFICATION_RATIONALE -> CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.notification_permission),
                summary = stringResource(R.string.notification_permission_rationale),
                confirmText = stringResource(R.string.wifi_permission_continue),
                cancelText = stringResource(R.string.not_now),
                onConfirm = { firstStart.confirm() },
                onDismiss = { firstStart.dismiss() },
            )
            CouiFirstStart.Prompt.BATTERY -> CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.battery_prompt_title),
                summary = stringResource(R.string.battery_prompt_message),
                confirmText = stringResource(R.string.battery_prompt_allow),
                cancelText = stringResource(R.string.not_now),
                onConfirm = { firstStart.confirm() },
                onDismiss = { firstStart.dismiss() },
            )
            null -> Unit
        }
        UnsupportedProfileCleanupDialogs(
            onLaunchSave = { name ->
                try {
                    unsupportedCleanupSave.launch(name)
                } catch (e: Exception) {
                    Logs.w(e)
                    UnsupportedProfileCleanupFlow.onBackupSaved(null)
                }
            },
            onMessage = { message -> showMessage(message) },
        )
        val importConfirm = pendingProfileImport
        if (importConfirm != null) {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.profile_import),
                summary = stringResource(R.string.profile_import_message, importConfirm.first),
                confirmText = stringResource(R.string.yes),
                cancelText = stringResource(android.R.string.cancel),
                onConfirm = {
                    pendingProfileImport = null
                    SubscribeFlows.importText(this@MainActivity, importConfirm.second)
                },
                onDismiss = { pendingProfileImport = null },
            )
        }
        val externalImport = pendingExternalImport
        if (externalImport != null) {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.validation_import_title),
                summary = externalImport.summary,
                confirmText = stringResource(R.string.yes),
                cancelText = stringResource(android.R.string.cancel),
                onConfirm = {
                    pendingExternalImport = null
                    executeExternalImport(externalImport)
                },
                onDismiss = { pendingExternalImport = null },
            )
        }
        val subscriptionReport = pendingSubscriptionReport
        if (subscriptionReport != null) {
            SubscriptionReportOverlay(
                title = subscriptionReport.title,
                text = subscriptionReport.text,
                actions = subscriptionReport.actions,
                onAction = { action ->
                    pendingSubscriptionReport = null
                    performSubscriptionReportAction(action)
                },
                onDismiss = { pendingSubscriptionReport = null },
            )
        }
        if (subscriptionReloadPrompt) {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.need_reload),
                confirmText = stringResource(R.string.apply),
                cancelText = stringResource(android.R.string.cancel),
                onConfirm = {
                    subscriptionReloadPrompt = false
                    if (DataStore.serviceState.started) ServiceBridge.reload()
                },
                onDismiss = { subscriptionReloadPrompt = false },
            )
        }
        val backupResult = backupResultMessage
        if (backupResult != null) {
            CouiConfirmDialog(
                show = true,
                title = stringResource(R.string.settings_backup),
                summary = backupResult,
                confirmText = stringResource(android.R.string.ok),
                cancelText = null,
                onConfirm = { dismissBackupResult() },
                onDismiss = { dismissBackupResult() },
            )
        }
        }
        Box(
            Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
        ) {
            CompositionLocalProvider(
                LocalPageBackdrop provides backdrop,
                LocalPopupMaterialBlur provides popupBlur,
                // Nothing inside the recording may sample it: components that blur their own
                // recorded node recurse in hwui (see CouiPage.kt).
                LocalMaterialBackdrop provides null,
            ) {
        NavDisplay(navController = nav) {
                entry<Route.Home> {
                    MainShell(
                        onStartRequest = { startFromUi() },
                        onTools = { target ->
                            nav.push(
                                when (target) {
                                    ToolTarget.Graphs -> Route.Graphs
                                    ToolTarget.Logs -> Route.Logs
                                    ToolTarget.Dashboard -> Route.Dashboard
                                    ToolTarget.Diagnostics -> Route.Diagnostics
                                    ToolTarget.Update -> Route.Update
                                    ToolTarget.CoreGroups -> Route.CoreGroups
                                }
                            )
                        },
                        onSettings = { target, highlightKey ->
                            nav.push(
                                when (target) {
                                    SettingsTarget.General -> Route.General(highlightKey)
                                    SettingsTarget.Appearance -> Route.Appearance(highlightKey)
                                    SettingsTarget.Inbound -> Route.Inbound(highlightKey)
                                    SettingsTarget.Tun -> Route.Tun(highlightKey)
                                    SettingsTarget.Routing -> Route.RoutingSettings(highlightKey)
                                    SettingsTarget.Dns -> Route.Dns(highlightKey)
                                    SettingsTarget.DnsAdvanced -> Route.DnsAdvanced(highlightKey)
                                    SettingsTarget.Presets -> Route.Presets(highlightKey)
                                    SettingsTarget.Testing -> Route.Testing(highlightKey)
                                    SettingsTarget.Subscriptions -> Route.Subscriptions(highlightKey)
                                    SettingsTarget.Core -> Route.Core(highlightKey)
                                    SettingsTarget.Warp -> Route.Warp(highlightKey)
                                    SettingsTarget.Root -> Route.Root
                                    SettingsTarget.Backup -> Route.Backup
                                    SettingsTarget.WebDav -> Route.WebDav
                                    SettingsTarget.About -> Route.About
                                    SettingsTarget.Update -> Route.Update
                                }
                            )
                        },
                        onEditProfile = { profile -> navigateProfileEditor(nav, profile.id, profile.type) },
                        onAddProfile = { pendingPickType = true },
                        onImportClipboard = importClipboard,
                        onImportUrl = { pendingImportUrl = true },
                        onImportFile = { importFile.launch(arrayOf("*/*")) },
                        onScan = { nav.push(Route.Scanner) },
                        onEditGroup = { groupId -> nav.push(Route.GroupEdit(groupId)) },
                        onAddSubscription = { pendingAddSubscription = true },
                        onOpenTestPanel = { nav.push(Route.TestPanel) },
                        onOpenServiceChecks = { nav.push(Route.ServiceChecks) },
                        vpnDenied = vpnDenied,
                        onDismissVpnDenied = { vpnDenied = false },
                    )
                }
                entry<Route.ProtocolEditCompose> { route ->
                    ProtocolEditorPage(
                        profileId = route.profileId,
                        type = route.protocolType,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        onEditJson = { dirty ->
                            nav.push(Route.JsonEdit(route.profileId, route.protocolType, dirty = dirty))
                        },
                    )
                }
                entry<Route.RawJsonEdit> { route ->
                    RawJsonEditorPage(
                        profileId = route.profileId,
                        type = route.protocolType,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        onEditJson = { dirty ->
                            nav.push(Route.JsonEdit(route.profileId, route.protocolType, fromRaw = true, dirty = dirty))
                        },
                    )
                }
                entry<Route.JsonEdit> { route ->
                    JsonEditPage(
                        profileId = route.profileId,
                        type = route.protocolType,
                        fromRaw = route.fromRaw,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        entryDirty = route.dirty,
                    )
                }
                entry<Route.Scanner> {
                    ScannerPage(onBack = { nav.pop() }, onResult = { text -> nav.pop(); SubscribeFlows.importText(this@MainActivity, text) })
                }
                entry<Route.GroupEdit> { route ->
                    GroupEditPage(
                        groupId = route.groupId,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                    )
                }
                entry<Route.Graphs> { GraphsPage(onBack = { nav.pop() }) }
                entry<Route.Logs> { LogsPage(onBack = { nav.pop() }) }
                entry<Route.Dashboard> { DashboardPage(onBack = { nav.pop() }) }
                entry<Route.Root> { RootPage(onBack = { nav.pop() }) }
                entry<Route.Diagnostics> { DiagnosticsPage(onBack = { nav.pop() }) }
                entry<Route.Update> { UpdatePage(onBack = { nav.pop() }) }
                entry<Route.CoreGroups> { CoreGroupsPage(onBack = { nav.pop() }) }
                entry<Route.ServiceChecks> { ServiceChecksPage(onBack = { nav.pop() }) }
                entry<Route.TestPanel> {
                    TestPanelPage(
                        onBack = { nav.pop() },
                        onOpenServiceChecks = { nav.push(Route.ServiceChecks) },
                    )
                }
                entry<Route.RouteTester> { route ->
                    RouteTesterPage(
                        routeId = route.routeId,
                        useDraft = route.useDraft,
                        onBack = { nav.pop() },
                    )
                }
                entry<Route.RouteProfiles> {
                    RouteProfilesPage(
                        onBack = { nav.pop() },
                        onEdit = { nav.push(Route.RouteEdit(it)) },
                        onRouteTester = { routeId -> nav.push(Route.RouteTester(routeId, useDraft = false)) },
                    )
                }
                entry<Route.RouteEdit> { route ->
                    RouteEditPage(
                        routeId = route.routeId,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        onEditRule = { index -> nav.push(Route.RouteRuleEdit(route.routeId, index)) },
                        onRouteTester = { nav.push(Route.RouteTester(route.routeId, useDraft = true)) },
                    )
                }
                entry<Route.RouteRuleEdit> { route ->
                    RouteRuleEditPage(
                        routeId = route.routeId,
                        ruleIndex = route.ruleIndex,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        onPickApps = { selected -> nav.push(Route.RuleAppPicker(selected)) },
                    )
                }
                entry<Route.RuleAppPicker> { route ->
                    AppPickerPage(
                        selected = route.selected,
                        onBack = { nav.pop() },
                        onDone = { values ->
                            DataStore.profileCacheStore.putString("package_name", values.joinToString("\n"))
                            DataStore.dirty = true
                            RouteDrafts.bump()
                            nav.pop()
                        },
                    )
                }
                entry<Route.PerApp> { PerAppPage(onBack = { nav.pop() }) }
                entry<Route.General> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_general), R.xml.settings_general, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Appearance> { route ->
                    AppearancePage(onBack = { nav.pop() }, highlightKey = route.highlightKey)
                }
                entry<Route.Inbound> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_inbound), R.xml.settings_inbound, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Tun> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_tun), R.xml.settings_tun, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.RoutingSettings> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_routing), R.xml.settings_routing, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Dns> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_dns), R.xml.settings_dns, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.DnsAdvanced> { route ->
                    XmlSettingsPage(stringResource(R.string.dns_advanced), R.xml.settings_dns_advanced, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Presets> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_presets), R.xml.settings_presets, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Testing> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_testing), R.xml.settings_testing, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Subscriptions> { route ->
                    XmlSettingsPage(stringResource(R.string.subscriptions), R.xml.settings_subscriptions, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Core> { route ->
                    XmlSettingsPage(stringResource(R.string.settings_core), R.xml.settings_core, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Warp> { route ->
                    XmlSettingsPage(stringResource(R.string.warp_page_title), R.xml.settings_warp, onBack = { nav.pop() }, highlightKey = route.highlightKey, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Backup> {
                    BackupPage(
                        onBack = {
                            if (!backupRestoreInProgress) {
                                cancelPendingBackup()
                                nav.pop()
                            }
                        },
                        onCreate = {
                            if (!backupBusy) {
                                try {
                                    backupCreate.launch(BackupFragment.fileName())
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    backupResultMessage = getString(R.string.backup_failed, e.readableMessage)
                                    backupResultRestart = false
                                }
                            }
                        },
                        onRestore = {
                            if (!backupBusy) {
                                try {
                                    backupRestore.launch(arrayOf("*/*"))
                                } catch (e: Exception) {
                                    Logs.w(e)
                                    backupResultMessage = getString(R.string.backup_restore_failed, e.readableMessage)
                                    backupResultRestart = false
                                }
                            }
                        },
                        onWebDav = { nav.push(Route.WebDav) },
                        busy = backupBusy,
                        busyText = backupBusyText,
                        pendingRestore = pendingBackupLoaded,
                        onConfirmRestore = { choice -> confirmBackupRestore(choice) },
                        onCancelRestore = { cancelPendingBackup() },
                    )
                }
                entry<Route.WebDav> { WebDavPage(onBack = { nav.pop() }) }
                entry<Route.About> { AboutPage(onBack = { nav.pop() }) }
                entry<Route.ProfileSelect> {
                    ProfileSelectPage(
                        onDone = {
                            nav.pop()
                            // Opened by the notification's switch action: leave the app once a profile is picked.
                            if (pendingSwitchFinish) {
                                pendingSwitchFinish = false
                                moveTaskToBack(true)
                            }
                        },
                        onBack = {
                            pendingSwitchFinish = false
                            nav.pop()
                        },
                    )
                }
            }
            }
        }
        }
        }
    }

    // ------------------------------------------------------------------------------------------------ backups

    private fun createBackupTo(uri: Uri) {
        if (backupBusy) return
        backupBusy = true
        backupCreateInProgress = true
        backupBusyText = getString(R.string.backup_creating)
        val selection = BackupExport.Selection(true, true, true, true)
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        BackupExport.write(selection, out)
                    } ?: error("cannot write $uri")
                }
            }
            backupCreateInProgress = false
            if (isFinishing || isDestroyed) return@launch
            backupBusy = false
            backupBusyText = null
            result.onSuccess {
                val included = listOf(
                    R.string.backup_part_profiles, R.string.backup_part_routes,
                    R.string.backup_part_settings, R.string.backup_part_ip_lists,
                ).joinToString(", ") { getString(it) }
                backupResultMessage = getString(R.string.backup_created, included)
                backupResultRestart = false
            }.onFailure {
                Logs.w(it)
                backupResultMessage = getString(R.string.backup_failed, BackupCoordinator.describeRestoreFailure(it))
                backupResultRestart = false
            }
        }
    }

    /**
     * Starts parsing [uri] into the pending restore confirmation. External backup URIs also open the
     * Backup page; a repeated URI while one is already pending/parsing is ignored (no duplicate flow).
     */
    private fun requestBackupRestore(uri: Uri, navigate: Boolean) {
        if (uri.scheme?.lowercase() != "content") {
            notifyImportProblem(getString(R.string.external_import_backup_content_only))
            return
        }
        if (pendingBackupUri == uri && (backupBusy || pendingBackupLoaded != null)) {
            if (navigate) openBackupPage()
            return
        }
        if (backupBusy) {
            notifyImportProblem(getString(R.string.restore_in_progress))
            return
        }
        pendingBackupLoaded?.discard()
        pendingBackupLoaded = null
        pendingBackupUri = uri
        backupBusy = true
        backupBusyText = getString(R.string.backup_reading)
        if (navigate) openBackupPage()
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        BackupRestore.load(input)
                    } ?: error("cannot read $uri")
                }
            }
            if (pendingBackupUri != uri) {
                loaded.onSuccess { it.discard() }
                return@launch
            }
            if (isFinishing || isDestroyed) {
                loaded.onSuccess { it.discard() }
                return@launch
            }
            backupBusy = false
            backupBusyText = null
            loaded.onSuccess { value ->
                if (!BackupRestore.available(value.contents).any()) {
                    value.discard()
                    pendingBackupUri = null
                    backupResultMessage = getString(R.string.backup_error_nothing)
                    backupResultRestart = false
                } else {
                    pendingBackupLoaded = value
                }
            }.onFailure { e ->
                Logs.w(e)
                pendingBackupUri = null
                backupResultMessage = BackupCoordinator.restoreFailure(this@MainActivity, e)
                backupResultRestart = false
            }
        }
    }

    private fun openBackupPage() {
        val nav = pendingNav
        if (nav != null) nav.pushUnique(Route.Backup) else pendingOpenBackup = true
    }

    private fun confirmBackupRestore(choice: BackupRestore.Choice) {
        val loaded = pendingBackupLoaded ?: return
        pendingBackupLoaded = null
        pendingBackupUri = null
        if (!choice.any()) {
            loaded.discard()
            backupResultMessage = getString(R.string.backup_restore_select_part)
            backupResultRestart = false
            return
        }
        if (backupBusy) {
            loaded.discard()
            return
        }
        backupBusy = true
        backupRestoreInProgress = true
        backupBusyText = getString(R.string.backup_restoring)
        lifecycleScope.launch {
            var wasRunning = false
            try {
                withContext(Dispatchers.IO) {
                    if (BackupCoordinator.isServiceRunning()) {
                        wasRunning = true
                        BackupCoordinator.stopServiceForRestore()
                    }
                }
                val warnings = withContext(Dispatchers.IO) { BackupRestore.restore(loaded, choice) }
                BackupCoordinator.applyRestoredState()
                BackupCoordinator.restartAfterRestore(wasRunning)
                backupRestoreInProgress = false
                if (isFinishing || isDestroyed) return@launch
                backupBusy = false
                backupBusyText = null
                backupResultMessage = if (warnings.isEmpty()) {
                    getString(R.string.backup_restored)
                } else {
                    getString(R.string.backup_restored_warnings, warnings.joinToString("\n") { "• $it" })
                }
                backupResultRestart = true
            } catch (e: CancellationException) {
                runCatching { loaded.discard() }
                BackupCoordinator.applyRestoredState()
                BackupCoordinator.restartAfterRestore(wasRunning)
                backupRestoreInProgress = false
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                runCatching { loaded.discard() }
                BackupCoordinator.restartAfterRestore(wasRunning)
                backupRestoreInProgress = false
                if (isFinishing || isDestroyed) return@launch
                backupBusy = false
                backupBusyText = null
                backupResultMessage = BackupCoordinator.restoreFailure(this@MainActivity, e)
                backupResultRestart = false
            }
        }
    }

    private fun cancelPendingBackup() {
        pendingBackupUri = null
        pendingBackupLoaded?.discard()
        pendingBackupLoaded = null
        // Never clear the busy flag of a create/restore that is still running; only cancel the pending parse.
        if (!backupRestoreInProgress && !backupCreateInProgress) {
            backupBusy = false
            backupBusyText = null
        }
    }

    private fun dismissBackupResult() {
        backupResultMessage = null
        val restart = backupResultRestart
        backupResultRestart = false
        if (restart) recreate()
    }

    /** Wi-Fi rules of the selected profile's routing ask for location access once before a start from here. */
    private fun startFromUi() {
        // The first connect explains what the VPN consent is for; "don't remind" skips it afterwards.
        if (!getSharedPreferences("first_start", MODE_PRIVATE).getBoolean("connect_consent_shown", false)) {
            pendingFirstConnect = true
            return
        }
        startAfterConsent()
    }

    private fun startAfterConsent() {
        if (DataStore.wifiPermissionAsked || WifiStateAccess.status(this) == WifiStateAccess.Status.OK) {
            launchConnect()
            return
        }
        lifecycleScope.launch {
            val usesWifi = withContext(Dispatchers.IO) {
                runCatching {
                    val groupId = ProfileManager.getProfile(DataStore.selectedProxy)?.groupId ?: -1L
                    RouteManager.routeFor(groupId).rules.any { rule ->
                        !rule.disabled && (rule.wifi_ssid.any { it.isNotBlank() } || rule.wifi_bssid.any { it.isNotBlank() })
                    }
                }.getOrDefault(false)
            }
            if (usesWifi) {
                DataStore.wifiPermissionAsked = true
                wifiFlow.run { launchConnect() }
            } else {
                launchConnect()
            }
        }
    }

    private fun launchConnect() {
        // Root eBPF mode runs the core as ProxyService; there is no VPN consent to request.
        if (DataStore.rootEbpf) {
            SagerNet.startService()
            return
        }
        if (DataStore.serviceMode == Key.MODE_VPN && VpnRequestActivity.otherVpnActive()) {
            showMessage(getString(R.string.vpn_other_active_notice))
        }
        try {
            vpnConnect.launch(null)
        } catch (_: ActivityNotFoundException) {
            pendingVpnConsentUnavailable = true
        } catch (_: SecurityException) {
            pendingVpnConsentUnavailable = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleImportIntent(intent)
        handleNavigationIntent(intent)
    }

    /** Notification / shortcut entries that open a page of the shell instead of a separate activity. */
    private fun handleNavigationIntent(intent: Intent) {
        val nav = pendingNav
        if (nav == null) {
            // Before the first composition: the shell consumes it once the nav controller exists.
            if (intent.getBooleanExtra(EXTRA_SWITCH, false) || intent.getBooleanExtra(EXTRA_UPDATE, false) ||
                intent.getBooleanExtra(EXTRA_SCAN, false)
            ) {
                pendingNavigation = intent
            }
            return
        }
        when {
            intent.getBooleanExtra(EXTRA_SWITCH, false) -> {
                pendingSwitchFinish = true
                nav.pushUnique(Route.ProfileSelect)
            }
            intent.getBooleanExtra(EXTRA_UPDATE, false) -> nav.pushUnique(Route.Update)
            intent.getBooleanExtra(EXTRA_SCAN, false) -> nav.pushUnique(Route.Scanner)
        }
    }

    private class ImportRejected(message: String) : Exception(message)

    private class InspectedUris(val backup: Uri?, val labels: List<String>)

    private fun notifyImportProblem(message: String) {
        showMessage(message)
    }

    private fun hasReadGrant(intent: Intent): Boolean =
        (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0

    /**
     * External VIEW / SEND / SEND_MULTIPLE entrants. Nothing is imported directly: files and links are
     * previewed and confirmed first, .thrbackup files open the Backup page's restore confirmation, and
     * file:// URIs are refused. The old cross-activity importTexts extra is gone (the in-app scanner
     * calls SubscribeFlows itself).
     */
    private fun handleImportIntent(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                val scheme = uri.scheme?.lowercase()
                when (scheme) {
                    "content" -> {
                        if (!hasReadGrant(intent)) {
                            notifyImportProblem(getString(R.string.external_import_untrusted))
                            return
                        }
                        inspectExternalUris(listOf(uri))
                    }

                    "file" -> notifyImportProblem(getString(R.string.external_import_untrusted))

                    else -> {
                        val link = uri.toString()
                        // A throne://add profile link keeps its existing parse + import confirmation.
                        if (scheme == "throne" && uri.host.equals("add", ignoreCase = true)) {
                            runOnDefaultDispatcher { importProfile(uri) }
                        } else {
                            stageExternalImport(
                                ExternalImportDraft(KIND_LINK, listOf(link), linkPreview(link))
                            )
                        }
                    }
                }
            }

            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (stream != null) {
                    if (!hasReadGrant(intent)) {
                        notifyImportProblem(getString(R.string.external_import_untrusted))
                        return
                    }
                    inspectExternalUris(listOf(stream))
                } else {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                        ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                    if (text != null) stageExternalText(text)
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val streams = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                if (streams.isNotEmpty()) {
                    if (!hasReadGrant(intent)) {
                        notifyImportProblem(getString(R.string.external_import_untrusted))
                        return
                    }
                    inspectExternalUris(streams)
                }
            }
        }
    }

    private fun stageExternalImport(draft: ExternalImportDraft) {
        val current = pendingExternalImport
        if (current != null && current.kind == draft.kind && current.values == draft.values) return
        pendingExternalImport = draft
    }

    /** Large confirmation payloads are parked in the cache directory instead of the saved-state Bundle. */
    private fun externalValuesFile(): File = File(cacheDir, "pending_external_import.bin")

    private fun writeExternalValues(values: List<String>): String {
        val file = externalValuesFile()
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(values.size)
            for (value in values) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                out.writeInt(bytes.size)
                out.write(bytes)
            }
        }
        return file.absolutePath
    }

    private fun readExternalValues(path: String): List<String>? = runCatching {
        val file = File(path)
        if (!file.exists() || file.length() > MAX_EXTERNAL_VALUES_FILE_BYTES) return null
        if (file.canonicalFile.parentFile != cacheDir.canonicalFile) return null
        DataInputStream(file.inputStream().buffered()).use { input ->
            val count = input.readInt()
            if (count !in 0..MAX_EXTERNAL_FILES) return null
            val values = ArrayList<String>(count)
            repeat(count) {
                val length = input.readInt()
                if (length !in 0..MAX_EXTERNAL_TEXT_BYTES) return null
                val bytes = ByteArray(length)
                input.readFully(bytes)
                values.add(String(bytes, Charsets.UTF_8))
            }
            values
        }
    }.getOrNull()

    private fun stageExternalText(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        if (text.length > MAX_EXTERNAL_TEXT_CHARS) {
            notifyImportProblem(getString(R.string.external_import_text_too_large))
            return
        }
        val preview = buildString {
            append(getString(R.string.external_import_source_shared_text))
            append("\n").append(getString(R.string.external_import_preview_length, text.length))
            append("\n\n").append(getString(R.string.external_import_preview_label)).append("\n")
            append(text.take(240))
            if (text.length > 240) append("…")
        }
        stageExternalImport(ExternalImportDraft(KIND_TEXT, listOf(text), preview))
    }

    private fun linkPreview(link: String): String = buildString {
        append(getString(R.string.external_import_source_external_link))
        append("\n\n")
        append(link.take(300))
        if (link.length > 300) append("…")
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun querySize(uri: Uri): Long? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }.getOrNull() ?: runCatching {
        contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { len -> len >= 0 } }
    }.getOrNull()

    /**
     * Inspects shared file URIs off the main thread: rejects file://, missing grants, oversized files
     * and too many items; a THRN magic opens the restore confirmation instead of a file import.
     */
    private fun inspectExternalUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size > MAX_EXTERNAL_FILES) {
            notifyImportProblem(getString(R.string.external_import_too_many_files))
            return
        }
        for (uri in uris) {
            if (uri.scheme?.lowercase() != "content") {
                notifyImportProblem(getString(R.string.external_import_untrusted))
                return
            }
        }
        lifecycleScope.launch {
            val inspected = withContext(Dispatchers.IO) {
                runCatching {
                    val labels = ArrayList<String>()
                    var backup: Uri? = null
                    for (uri in uris) {
                        val name = queryDisplayName(uri) ?: uri.lastPathSegment ?: uri.toString()
                        val magic = try {
                            contentResolver.openInputStream(uri)?.use { ThrBackup.hasMagic(it) } == true
                        } catch (e: Exception) {
                            throw ImportRejected(e.readableMessage)
                        }
                        val size = querySize(uri)
                        // Backups go to their own restore confirmation and may legitimately be large;
                        // ordinary shared config files are capped more tightly than SubscribeFlows' 50 MB.
                        if (!magic) {
                            if (size != null && size > MAX_EXTERNAL_FILE_BYTES) {
                                throw ImportRejected(getString(R.string.external_import_file_too_large, name))
                            }
                            if (size == null) {
                                val tooLarge = try {
                                    contentResolver.openInputStream(uri)?.use { input ->
                                        val buffer = ByteArray(64 * 1024)
                                        var total = 0L
                                        while (true) {
                                            val read = input.read(buffer)
                                            if (read < 0) break
                                            total += read
                                            if (total > MAX_EXTERNAL_FILE_BYTES) return@use true
                                        }
                                        false
                                    } ?: false
                                } catch (e: Exception) {
                                    throw ImportRejected(e.readableMessage)
                                }
                                if (tooLarge) throw ImportRejected(getString(R.string.external_import_file_too_large, name))
                            }
                        }
                        if (magic) backup = uri
                        labels += if (size != null && size >= 0) {
                            "$name (${android.text.format.Formatter.formatShortFileSize(applicationContext, size)})"
                        } else {
                            name
                        }
                    }
                    InspectedUris(backup, labels)
                }
            }
            if (isFinishing || isDestroyed) return@launch
            val result = inspected.getOrNull()
            if (result == null) {
                notifyImportProblem(
                    inspected.exceptionOrNull()?.readableMessage ?: getString(R.string.external_import_untrusted)
                )
                return@launch
            }
            val backupUri = result.backup
            if (backupUri != null) {
                if (uris.size != 1) {
                    notifyImportProblem(getString(R.string.external_import_backup_one_at_a_time))
                } else if (BackupEntry.open(this@MainActivity, backupUri)) {
                    val pending = BackupEntry.takePending() ?: backupUri
                    requestBackupRestore(pending, navigate = true)
                } else {
                    notifyImportProblem(getString(R.string.external_import_backup_open_failed))
                }
                return@launch
            }
            val summary = buildString {
                append(getString(R.string.external_import_source_shared_files))
                append("\n").append(getString(R.string.external_import_preview_files, uris.size))
                append("\n\n")
                result.labels.take(5).forEach { append("• ").append(it).append('\n') }
                if (result.labels.size > 5) {
                    append(getString(R.string.external_import_preview_more, result.labels.size - 5))
                }
            }.trim()
            stageExternalImport(
                ExternalImportDraft(KIND_URIS, uris.map { it.toString() }, summary)
            )
        }
    }

    private fun executeExternalImport(draft: ExternalImportDraft) {
        when (draft.kind) {
            KIND_TEXT -> draft.values.firstOrNull()?.let { SubscribeFlows.importText(this@MainActivity, it) }
            KIND_URIS -> {
                val uris = draft.values.mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
                if (uris.isNotEmpty()) SubscribeFlows.importUris(this@MainActivity, uris)
            }

            KIND_LINK -> draft.values.firstOrNull()?.let { executeExternalLink(it) }
        }
    }

    private fun executeExternalLink(link: String) {
        val uri = Uri.parse(link)
        val scheme = uri.scheme?.lowercase()
        val wrapped = ProfileImport.unwrapSubscriptionLink(link)
        if (!wrapped.none || scheme == "clash" || (scheme == "throne" && !uri.host.equals("add", ignoreCase = true))) {
            SubscribeFlows.importText(this@MainActivity, link)
        } else {
            runOnDefaultDispatcher { importProfile(uri) }
        }
    }

    /** A profile link opened from outside: confirmed, then imported into the current group. */
    private suspend fun importProfile(uri: Uri) {
        val link = uri.toString()
        val result = try {
            ProfileImport.parse(
                link,
                SettingsMapper.buildContext(),
            )
        } catch (e: Exception) {
            Logs.w(e)
            return
        }
        val profile = result.outbounds.firstOrNull() ?: return
        withContext(Dispatchers.Main) {
            if (isFinishing || isDestroyed) return@withContext
            pendingProfileImport = profile.displayName() to link
        }
    }

    /** The action rows of the settings screens: system settings intents, the JSON editors, the WARP entry. */
    private fun handleSettingsAction(row: SettingRow, nav: NavController) {
        when (row.key) {
            "alwaysOnVpn" -> AlwaysOnVpn.openSettings(this)
            "batteryOptimization" -> BatteryOptimizations.launch(
                this, BatteryOptimizations.actionIntent(this)
            )
            "backgroundRestrictions" -> OemBackground.open(this)
            "proxyApps" -> {
                // The row body opens the app list; the switch beside it owns the on/off (the View
                // switch turned the mode on as it opened the list — the divided row keeps them apart).
                nav.push(Route.PerApp)
            }
            "settingsWarp" -> nav.push(Route.Warp())
            "dnsAdvanced" -> nav.push(Route.DnsAdvanced())
            "routeProfiles", "currentRouteProfile" -> nav.push(Route.RouteProfiles)
            "service_check_services" -> nav.push(Route.ServiceChecks)
            "tunRestoreRanges" -> {
                SettingsRegistry.VPN_PRIVATE_RANGES.write(
                    DataStore.configurationStore,
                    SettingsRegistry.DEFAULT_PRIVATE_RANGES,
                )
                SettingsBehavior.reloadIfRunning()
            }
            "tunRestoreAddresses" -> {
                val registry = SettingsRegistry
                registry.VPN_TUN_IPV4_CIDR.write(DataStore.configurationStore, registry.VPN_TUN_IPV4_CIDR.default)
                registry.VPN_TUN_IPV6_CIDR.write(DataStore.configurationStore, registry.VPN_TUN_IPV6_CIDR.default)
                SettingsBehavior.reloadIfRunning()
            }
            else -> { /* rows handled by their own pages */ }
        }
    }

    override fun onResume() {
        super.onResume()
        // Keep the recents exclusion in step with the stored setting after returning from any page.
        BackupCoordinator.applyHideFromRecentApps(this, DataStore.hideFromRecentApps)
    }

    /**
     * Opens the COUI protocol editor for a supported type, the whole-JSON editor for a type this build cannot model
     * (tailscale, unknown types), or the type picker for a new profile. The View editors are never launched.
     */
    private fun navigateProfileEditor(nav: NavController, profileId: Long, type: String) {
        val effectiveType = if (profileId > 0) {
            ProfileManager.getProfile(profileId)?.type ?: type
        } else type
        when {
            effectiveType.isEmpty() -> pendingPickType = true
            effectiveType in ProtocolBindings.SUPPORTED -> nav.pushUnique(Route.ProtocolEditCompose(profileId, effectiveType))
            else -> nav.pushUnique(Route.RawJsonEdit(profileId, effectiveType))
        }
    }

    /** Notification / deep-link pushes never stack an identical target twice. */
    private fun NavController.pushUnique(route: Route) {
        if (backStack.lastOrNull() != route) push(route)
    }

    private var pendingPickType by mutableStateOf(false)
    private var pendingProtocolEdit by mutableStateOf<Pair<Long, String>?>(null)
    private var pendingRawJsonEdit by mutableStateOf<Pair<Long, String>?>(null)

    /** Mirrors the legacy SubscriptionReportDialog.observe/handle behavior without depending on a View window. */
    private suspend fun handleSubscriptionReport(report: SubscriptionClient.Report) {
        when {
            report.reload -> {
                if (DataStore.serviceState.started) subscriptionReloadPrompt = true
            }
            report.error -> {
                val message = report.text.ifBlank { report.title }
                val groupName = if (report.gid > 0) {
                    withContext(Dispatchers.IO) { GroupRepo.get(report.gid)?.displayName() }
                } else {
                    null
                }
                val shown = if (groupName != null) "$groupName: $message" else message
                if (shown.isNotBlank()) showMessage(shown)
            }
            report.popup -> {
                val groupName = if (report.gid > 0) {
                    withContext(Dispatchers.IO) { GroupRepo.get(report.gid)?.displayName() }
                } else {
                    null
                }
                val title = report.title.ifBlank { getString(R.string.grp_change_of, groupName.orEmpty()) }
                pendingSubscriptionReport = SubscriptionReportUi(title, report.text, report.actions)
            }
            report.title.isEmpty() && report.text.isNotBlank() -> {
                showMessage(report.text)
            }
        }
    }

    private fun performSubscriptionReportAction(action: ReportAction) {
        runOnDefaultDispatcher {
            try {
                when (action.kind) {
                    ReportAction.SEND_HWID -> {
                        val stored = GroupFields.update(action.gid) {
                            if (!it.archive) it.subOptions = it.subOptions.copy(sendHwid = SendHwid.ON)
                        } ?: return@runOnDefaultDispatcher
                        if (stored.archive) return@runOnDefaultDispatcher
                        GroupRepo.postUpdate(action.gid)
                        SubscriptionClient.refreshGroup(action.gid, showDiff = true)
                    }
                    ReportAction.ADD_SUBSCRIPTIONS -> {
                        var last = -1L
                        for (subscription in action.subscriptions) {
                            val gid = SubscriptionClient.subscribeUrl(subscription.url, subscription.name, autoUpdate = true)
                            if (gid > 0) last = gid
                        }
                        if (last > 0) GroupRepo.setCurrent(last)
                    }
                }
            } catch (e: Exception) {
                Logs.w(e)
            }
        }
    }

    companion object {
        private const val MAX_EXTERNAL_FILE_BYTES = 10L * 1024 * 1024
        private const val MAX_EXTERNAL_FILES = 32
        private const val MAX_EXTERNAL_TEXT_CHARS = 400_000
        private const val MAX_EXTERNAL_TEXT_BYTES = MAX_EXTERNAL_TEXT_CHARS * 4
        private const val MAX_EXTERNAL_VALUES_FILE_BYTES = 2L * 1024 * 1024
        private const val MAX_PERSISTED_EXTERNAL_CHARS = 16_000

        private const val KIND_TEXT = "text"
        private const val KIND_URIS = "uris"
        private const val KIND_LINK = "link"

        private const val KEY_PENDING_IMPORT_URL = "pendingImportUrl"
        private const val KEY_PENDING_FIRST_CONNECT = "pendingFirstConnect"
        private const val KEY_PENDING_PICK_TYPE = "pendingPickType"
        private const val KEY_PENDING_ADD_SUBSCRIPTION = "pendingAddSubscription"
        private const val KEY_PENDING_SWITCH_FINISH = "pendingSwitchFinish"
        private const val KEY_PENDING_OPEN_BACKUP = "pendingOpenBackup"
        private const val KEY_PROTOCOL_ID = "pendingProtocolId"
        private const val KEY_PROTOCOL_TYPE = "pendingProtocolType"
        private const val KEY_RAW_ID = "pendingRawId"
        private const val KEY_RAW_TYPE = "pendingRawType"
        private const val KEY_PROFILE_NAME = "pendingProfileName"
        private const val KEY_PROFILE_LINK = "pendingProfileLink"
        private const val KEY_EXTERNAL_KIND = "pendingExternalKind"
        private const val KEY_EXTERNAL_VALUES = "pendingExternalValues"
        private const val KEY_EXTERNAL_VALUES_FILE = "pendingExternalValuesFile"
        private const val KEY_EXTERNAL_SUMMARY = "pendingExternalSummary"
        private const val KEY_PENDING_BACKUP_URI = "pendingBackupUri"
        private const val KEY_BACKUP_RESULT = "backupResultMessage"
        private const val KEY_BACKUP_RESULT_RESTART = "backupResultRestart"
        private const val KEY_SUBSCRIPTION_REPORT_TITLE = "subscriptionReportTitle"
        private const val KEY_SUBSCRIPTION_REPORT_TEXT = "subscriptionReportText"
        private const val KEY_SUBSCRIPTION_REPORT_ACTIONS = "subscriptionReportActions"
        private const val KEY_SUBSCRIPTION_RELOAD_PROMPT = "subscriptionReloadPrompt"
        private const val KEY_PENDING_NAVIGATION = "pendingNavigation"

        /** Open the profile picker (the notification's switch action); picking leaves the app again. */
        const val EXTRA_SWITCH = "openSwitch"

        /** Open the update page (the update notifications). */
        const val EXTRA_UPDATE = "openUpdate"

        /** Open the QR scanner (the launcher shortcut). */
        const val EXTRA_SCAN = "openScan"

        /** The notification's switch action: the picker, then back out of the app. */
        fun switchIntent(context: Context): Intent = openIntent(context, EXTRA_SWITCH)

        /** The update notifications' tap target. */
        fun updateIntent(context: Context): Intent = openIntent(context, EXTRA_UPDATE)

        /** The launcher scan shortcut's target. */
        fun scanIntent(context: Context): Intent = openIntent(context, EXTRA_SCAN)

        private fun openIntent(context: Context, extra: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(extra, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    }
}
