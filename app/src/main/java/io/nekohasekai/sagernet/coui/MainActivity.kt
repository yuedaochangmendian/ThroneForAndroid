package io.nekohasekai.sagernet.coui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.nav.core.NavDisplay
import io.github.suqi8.coui.kmp.nav.core.rememberNavController
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.bg.VpnAuthClient
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.backup.BackupEntry
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.ui.MessageStore
import io.nekohasekai.sagernet.ui.SubscribeFlows
import io.nekohasekai.sagernet.ui.VpnRequestActivity
import io.nekohasekai.sagernet.ui.WifiPermissionFlow
import io.nekohasekai.sagernet.utils.AppShortcuts
import io.nekohasekai.sagernet.utils.PlatformNotifications
import io.nekohasekai.sagernet.utils.WifiStateAccess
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
            Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
        } else {
            vpnDenied = false
        }
    }

    /** The last VPN consent was denied: the home page keeps a retryable TopTips until dismissed or granted. */
    private var vpnDenied by mutableStateOf(false)

    /** The first-connect informed consent (OverlaySecurityDialog); "don't remind" persists in first_start prefs. */
    private var pendingFirstConnect by mutableStateOf(false)

    /** A profile link opened from outside, awaiting the import confirmation: display name to the link. */
    private var pendingProfileImport by mutableStateOf<Pair<String, String>?>(null)

    /** The notification's switch action opened the picker: picking a profile leaves the app again. */
    private var pendingSwitchFinish = false

    /** A navigation intent that arrived before the first composition. */
    private var pendingNavigation: Intent? = null

    private val backupCreate = registerForActivityResult(io.nekohasekai.sagernet.ui.SaveDocument("application/octet-stream")) { uri ->
        if (uri != null) runOnDefaultDispatcher {
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    io.nekohasekai.sagernet.database.backup.BackupExport.write(
                        io.nekohasekai.sagernet.database.backup.BackupExport.Selection(true, true, true, true), out
                    )
                }
            } catch (e: Exception) { io.nekohasekai.sagernet.ktx.Logs.w(e) }
        }
    }

    private val backupRestore = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runOnDefaultDispatcher {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    val loaded = io.nekohasekai.sagernet.database.backup.BackupRestore.load(input)
                    val choice = io.nekohasekai.sagernet.database.backup.BackupRestore.available(loaded.contents)
                    io.nekohasekai.sagernet.database.backup.BackupRestore.restore(loaded, choice)
                    loaded.discard()
                }
            } catch (e: Exception) { io.nekohasekai.sagernet.ktx.Logs.w(e) }
        }
    }

    private val importFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) SubscribeFlows.importUris(this, listOf(uri))
    }

    private var pendingImportUrl by androidx.compose.runtime.mutableStateOf(false)

    private lateinit var wifiFlow: WifiPermissionFlow
    private lateinit var firstStart: CouiFirstStart

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MessageStore.setCurrentActivity(this)
        ServiceBridge.install()
        CouiAppearance.install()

        wifiFlow = WifiPermissionFlow(this)
        firstStart = CouiFirstStart(this) { pendingNav?.push(Route.General) }

        setContent {
            val mode = rememberCouiSchemeMode()
            val blur = rememberCouiBlurEnabled()
            val controller = remember(mode) { ThemeController(mode) }
            COUITheme(controller = controller) {
                CompositionLocalProvider(LocalCouiBlurEnabled provides blur) {
                    AppShell()
                }
            }
        }

        if (savedInstanceState == null) {
            firstStart.start()
            intent?.let(::handleImportIntent)
            intent?.let(::handleNavigationIntent)
            if (intent?.getBooleanExtra(PlatformNotifications.EXTRA_WIFI_PERMISSION, false) == true) {
                wifiFlow.run()
            }
            runOnDefaultDispatcher { AppShortcuts.publish(applicationContext) }
        }
    }

    /** The nav controller of the current composition, for the activity-level flows (first start, imports). */
    private var pendingNav: io.github.suqi8.coui.kmp.nav.core.NavController? = null

    private var pendingAddSubscription by androidx.compose.runtime.mutableStateOf(false)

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
        // A connection started elsewhere (notification, tile, widget) clears the denied notice too.
        val serviceState by ServiceBridge.state.collectAsStateWithLifecycle()
        LaunchedEffect(serviceState) {
            if (serviceState == io.nekohasekai.sagernet.bg.BaseService.State.Connected) vpnDenied = false
        }
        Scaffold(contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)) { _ ->
        if (pendingImportUrl) {
            ImportUrlDialog(
                onDismiss = { pendingImportUrl = false },
                onConfirm = { url -> pendingImportUrl = false; SubscribeFlows.importText(this@MainActivity, url) },
            )
        }
        val pe = pendingProtocolEdit
        if (pe != null) {
            androidx.compose.runtime.LaunchedEffect(pe) {
                pendingProtocolEdit = null
                nav.push(Route.ProtocolEditCompose(pe.first, pe.second))
            }
        }
        val re = pendingRawJsonEdit
        if (re != null) {
            androidx.compose.runtime.LaunchedEffect(re) {
                pendingRawJsonEdit = null
                nav.push(Route.RawJsonEdit(re.first, re.second))
            }
        }
        if (pendingPickType) {
            val types = listOf("shadowsocks","vmess","vless","trojan","hysteria","tuic","anytls","shadowtls","ssh","naive","mieru","snell","wireguard","trusttunnel","dnstt","masterdns","direct","masque","openvpn","openconnect","socks","http","xrayvless","chain","autoselector","custom")
            CouiChoiceDialog(
                show = true,
                title = getString(R.string.add_profile),
                items = types,
                onPick = { i -> pendingPickType = false; nav.push(Route.ProfileEdit(0L, types[i])) },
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
                            val gid = io.nekohasekai.sagernet.group.SubscriptionClient.subscribeUrl(url, name, autoUpdate)
                            if (gid > 0) io.nekohasekai.sagernet.database.GroupRepo.setCurrent(gid)
                        } catch (e: Exception) {
                            io.nekohasekai.sagernet.ktx.Logs.w(e)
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
                                }
                            )
                        },
                        onSettings = { target ->
                            nav.push(
                                when (target) {
                                    SettingsTarget.General -> Route.General
                                    SettingsTarget.Appearance -> Route.Appearance
                                    SettingsTarget.Inbound -> Route.Inbound
                                    SettingsTarget.Tun -> Route.Tun
                                    SettingsTarget.Routing -> Route.RoutingSettings
                                    SettingsTarget.Dns -> Route.Dns
                                    SettingsTarget.DnsAdvanced -> Route.DnsAdvanced
                                    SettingsTarget.Presets -> Route.Presets
                                    SettingsTarget.Testing -> Route.Testing
                                    SettingsTarget.Subscriptions -> Route.Subscriptions
                                    SettingsTarget.Core -> Route.Core
                                    SettingsTarget.Warp -> Route.Warp
                                    SettingsTarget.XrayGeo -> Route.XrayGeo
                                    SettingsTarget.Backup -> Route.Backup
                                    SettingsTarget.WebDav -> Route.WebDav
                                    SettingsTarget.About -> Route.About
                                    SettingsTarget.Update -> Route.Update
                                }
                            )
                        },
                        onEditProfile = { profile -> nav.push(Route.ProfileEdit(profile.id, profile.type)) },
                        onAddProfile = { pendingPickType = true },
                        onImportClipboard = {
                            val clip = SagerNet.clipboard.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
                            if (!clip.isNullOrBlank()) SubscribeFlows.importText(this@MainActivity, clip)
                        },
                        onImportUrl = { pendingImportUrl = true },
                        onImportFile = { importFile.launch(arrayOf("*/*")) },
                        onScan = { nav.push(Route.Scanner) },
                        onEditGroup = { groupId -> nav.push(Route.GroupEdit(groupId)) },
                        onAddSubscription = { pendingAddSubscription = true },
                        vpnDenied = vpnDenied,
                        onDismissVpnDenied = { vpnDenied = false },
                    )
                }
                entry<Route.ProtocolEditCompose> { route ->
                    ProtocolEditorPage(
                        profileId = route.profileId,
                        type = route.type,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        onEditJson = { dirty ->
                            nav.push(Route.JsonEdit(route.profileId, route.type, dirty = dirty))
                        },
                    )
                }
                entry<Route.RawJsonEdit> { route ->
                    RawJsonEditorPage(
                        profileId = route.profileId,
                        type = route.type,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        onEditJson = { dirty ->
                            nav.push(Route.JsonEdit(route.profileId, route.type, fromRaw = true, dirty = dirty))
                        },
                    )
                }
                entry<Route.JsonEdit> { route ->
                    JsonEditPage(
                        profileId = route.profileId,
                        type = route.type,
                        fromRaw = route.fromRaw,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        entryDirty = route.dirty,
                    )
                }
                entry<Route.ProfileEdit> { route ->
                    androidx.compose.runtime.LaunchedEffect(route) {
                        openProfileEditor(route.profileId, route.type)
                        nav.pop()
                    }
                }
                entry<Route.Profiles> {
                    ProfilesPage(
                        onBack = { nav.pop() },
                        onEdit = { nav.push(Route.ProfileEdit(it.id, it.type)) },
                        onAdd = { pendingPickType = true },
                        onImportClipboard = {
                            val clip = SagerNet.clipboard.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
                            if (!clip.isNullOrBlank()) SubscribeFlows.importText(this@MainActivity, clip)
                        },
                        onImportUrl = { pendingImportUrl = true },
                        onImportFile = { importFile.launch(arrayOf("*/*")) },
                        onScan = { nav.push(Route.Scanner) },
                    )
                }
                entry<Route.Scanner> {
                    ScannerPage(onBack = { nav.pop() }, onResult = { text -> nav.pop(); SubscribeFlows.importText(this@MainActivity, text) })
                }
                entry<Route.Groups> {
                    GroupsPage(
                        onBack = { nav.pop() },
                        onEditGroup = { nav.push(Route.GroupEdit(it)) },
                        onAddSubscription = { pendingAddSubscription = true },
                    )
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
                entry<Route.Diagnostics> { DiagnosticsPage(onBack = { nav.pop() }) }
                entry<Route.Update> { UpdatePage(onBack = { nav.pop() }) }
                entry<Route.RouteProfiles> {
                    RouteProfilesPage(
                        onBack = { nav.pop() },
                        onEdit = { nav.push(Route.RouteEdit(it)) },
                        onPerApp = { nav.push(Route.PerApp) },
                    )
                }
                entry<Route.RouteEdit> { route ->
                    RouteEditPage(
                        routeId = route.routeId,
                        onBack = { nav.pop() },
                        onSaved = { nav.pop() },
                        onEditRule = { index -> nav.push(Route.RouteRuleEdit(route.routeId, index)) },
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
                entry<Route.General> {
                    XmlSettingsPage(stringResource(R.string.settings_general), R.xml.settings_general, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Appearance> { AppearancePage(onBack = { nav.pop() }) }
                entry<Route.Inbound> {
                    XmlSettingsPage(stringResource(R.string.settings_inbound), R.xml.settings_inbound, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Tun> {
                    XmlSettingsPage(stringResource(R.string.settings_tun), R.xml.settings_tun, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.RoutingSettings> {
                    XmlSettingsPage(stringResource(R.string.settings_routing), R.xml.settings_routing, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Dns> {
                    XmlSettingsPage(stringResource(R.string.settings_dns), R.xml.settings_dns, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.DnsAdvanced> {
                    XmlSettingsPage(stringResource(R.string.dns_advanced), R.xml.settings_dns_advanced, onBack = { nav.pop() })
                }
                entry<Route.Presets> {
                    XmlSettingsPage(stringResource(R.string.settings_presets), R.xml.settings_presets, onBack = { nav.pop() })
                }
                entry<Route.Testing> {
                    XmlSettingsPage(stringResource(R.string.settings_testing), R.xml.settings_testing, onBack = { nav.pop() })
                }
                entry<Route.Subscriptions> {
                    XmlSettingsPage(stringResource(R.string.subscriptions), R.xml.settings_subscriptions, onBack = { nav.pop() })
                }
                entry<Route.Core> {
                    XmlSettingsPage(stringResource(R.string.settings_core), R.xml.settings_core, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Warp> {
                    XmlSettingsPage("WARP", R.xml.settings_warp, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.XrayGeo> {
                    XmlSettingsPage(stringResource(R.string.xray_geo_assets), R.xml.settings_xray_geo, onBack = { nav.pop() }, onAction = { row -> handleSettingsAction(row, nav) })
                }
                entry<Route.Backup> {
                    BackupPage(
                        onBack = { nav.pop() },
                        onCreate = { backupCreate.launch(io.nekohasekai.sagernet.ui.BackupFragment.fileName()) },
                        onRestore = { backupRestore.launch(arrayOf("*/*")) },
                        onWebDav = { nav.push(Route.WebDav) },
                    )
                }
                entry<Route.WebDav> { WebDavPage(onBack = { nav.pop() }) }
                entry<Route.About> { AboutPage(onBack = { nav.pop() }) }
                entry<Route.ProfileSelect> {
                    ProfileSelectPage(onDone = {
                        nav.pop()
                        // Opened by the notification's switch action: leave the app once a profile is picked.
                        if (pendingSwitchFinish) {
                            pendingSwitchFinish = false
                            moveTaskToBack(true)
                        }
                    })
                }
                entry<Route.VpnAuth> { route ->
                    VpnAuthPage(tag = route.tag, onDone = { nav.pop() })
                }
            }
        }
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
                    io.nekohasekai.sagernet.database.RouteManager.routeFor(groupId).rules.any { rule ->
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
        try {
            vpnConnect.launch(null)
        } catch (_: ActivityNotFoundException) {
            VpnRequestActivity.showConsentUnavailable(this)
        } catch (_: SecurityException) {
            VpnRequestActivity.showConsentUnavailable(this)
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
                intent.getBooleanExtra(EXTRA_SCAN, false) || intent.getBooleanExtra(EXTRA_VPN_AUTH, false)
            ) {
                pendingNavigation = intent
            }
            return
        }
        when {
            intent.getBooleanExtra(EXTRA_SWITCH, false) -> {
                pendingSwitchFinish = true
                nav.push(Route.ProfileSelect())
            }
            intent.getBooleanExtra(EXTRA_UPDATE, false) -> nav.push(Route.Update)
            intent.getBooleanExtra(EXTRA_SCAN, false) -> nav.push(Route.Scanner)
            intent.getBooleanExtra(EXTRA_VPN_AUTH, false) -> {
                val tag = intent.getStringExtra(EXTRA_VPN_AUTH_TAG)
                if (tag != null) nav.push(Route.VpnAuth(tag))
            }
        }
    }

    private fun handleImportIntent(intent: Intent) {
        intent.getStringArrayListExtra(EXTRA_IMPORT_TEXTS)?.let {
            SubscribeFlows.importTexts(this, it)
            return
        }
        when (intent.action) {
            Intent.ACTION_VIEW -> openLink(intent.data ?: return)
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (stream != null) openFile(stream)
                else intent.getStringExtra(Intent.EXTRA_TEXT)?.let { SubscribeFlows.importText(this, it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val streams = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                if (streams.size == 1) openFile(streams[0]) else SubscribeFlows.importUris(this, streams)
            }
        }
    }

    private fun openLink(uri: Uri) {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "content" || scheme == "file") return openFile(uri)
        val link = uri.toString()
        val wrapped = io.nekohasekai.sagernet.outbound.`import`.ProfileImport.unwrapSubscriptionLink(link)
        if (!wrapped.none || scheme == "clash" || scheme == "throne" && !uri.host.equals("add", ignoreCase = true)) {
            SubscribeFlows.importText(this, link)
        } else {
            runOnDefaultDispatcher { importProfile(uri) }
        }
    }

    private fun openFile(uri: Uri) {
        runOnDefaultDispatcher {
            if (!BackupEntry.open(this@MainActivity, uri)) SubscribeFlows.importUris(this@MainActivity, listOf(uri))
        }
    }

    /** A profile link opened from outside: confirmed, then imported into the current group. */
    private suspend fun importProfile(uri: Uri) {
        val link = uri.toString()
        val result = try {
            io.nekohasekai.sagernet.outbound.`import`.ProfileImport.parse(
                link,
                io.nekohasekai.sagernet.database.SettingsMapper.xrayVlessPreference(),
                io.nekohasekai.sagernet.database.SettingsMapper.buildContext(),
            )
        } catch (e: Exception) {
            Logs.w(e)
            return
        }
        val profile = result.outbounds.firstOrNull() ?: return
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            if (isFinishing || isDestroyed) return@withContext
            pendingProfileImport = profile.displayName() to link
        }
    }

    override fun onStart() {
        super.onStart()
        promptVpnSignIn()
    }

    private fun promptVpnSignIn() {
        val challenge = VpnAuthClient.unprompted() ?: return
        VpnAuthClient.markPrompted(challenge)
        pendingNav?.push(Route.VpnAuth(challenge.tag))
    }


    /** The action rows of the settings screens: system settings intents, the JSON editors, the WARP entry. */
    private fun handleSettingsAction(row: SettingRow, nav: io.github.suqi8.coui.kmp.nav.core.NavController) {
        when (row.key) {
            "alwaysOnVpn" -> io.nekohasekai.sagernet.utils.AlwaysOnVpn.openSettings(this)
            "batteryOptimization" -> io.nekohasekai.sagernet.utils.BatteryOptimizations.launch(
                this, io.nekohasekai.sagernet.utils.BatteryOptimizations.actionIntent(this)
            )
            "backgroundRestrictions" -> io.nekohasekai.sagernet.utils.OemBackground.open(this)
            "proxyApps" -> {
                // The row body opens the app list; the switch beside it owns the on/off (the View
                // switch turned the mode on as it opened the list — the divided row keeps them apart).
                nav.push(Route.PerApp)
            }
            "settingsWarp" -> nav.push(Route.Warp)
            "dnsAdvanced" -> nav.push(Route.DnsAdvanced)
            "xrayGeoAssets" -> nav.push(Route.XrayGeo)
            "routeProfiles" -> nav.push(Route.RouteProfiles)
            "currentRouteProfile" -> nav.push(Route.RouteProfiles)
            "tunRestoreRanges" -> {
                io.nekohasekai.sagernet.database.SettingsRegistry.VPN_PRIVATE_RANGES.write(
                    DataStore.configurationStore,
                    io.nekohasekai.sagernet.database.SettingsRegistry.DEFAULT_PRIVATE_RANGES,
                )
                SagerNet.reloadService()
            }
            "tunRestoreAddresses" -> {
                val registry = io.nekohasekai.sagernet.database.SettingsRegistry
                registry.VPN_TUN_IPV4_CIDR.write(DataStore.configurationStore, registry.VPN_TUN_IPV4_CIDR.default)
                registry.VPN_TUN_IPV6_CIDR.write(DataStore.configurationStore, registry.VPN_TUN_IPV6_CIDR.default)
                SagerNet.reloadService()
            }
            else -> { /* fragment rows handled by their own pages */ }
        }
    }

    /**
     * Opens the COUI protocol editor for a supported type, the whole-JSON editor for a type this build cannot model
     * (tailscale, unknown types), or the type picker for a new profile. The View editors are never launched.
     */
    private fun openProfileEditor(profileId: Long, type: String) {
        val effectiveType = if (profileId > 0) {
            io.nekohasekai.sagernet.database.ProfileManager.getProfile(profileId)?.type ?: type
        } else type
        when {
            effectiveType.isEmpty() -> pendingPickType = true
            effectiveType in ProtocolBindings.SUPPORTED -> pendingProtocolEdit = Pair(profileId, effectiveType)
            else -> pendingRawJsonEdit = Pair(profileId, effectiveType)
        }
    }

    private var pendingPickType by androidx.compose.runtime.mutableStateOf(false)
    private var pendingProtocolEdit by androidx.compose.runtime.mutableStateOf<Pair<Long, String>?>(null)
    private var pendingRawJsonEdit by androidx.compose.runtime.mutableStateOf<Pair<Long, String>?>(null)

    companion object {
        const val EXTRA_IMPORT_TEXTS = "importTexts"

        /** Open the profile picker (the notification's switch action); picking leaves the app again. */
        const val EXTRA_SWITCH = "openSwitch"

        /** Open the update page (the update notifications). */
        const val EXTRA_UPDATE = "openUpdate"

        /** Open the QR scanner (the launcher shortcut). */
        const val EXTRA_SCAN = "openScan"

        /** Open the VPN sign-in prompt of [EXTRA_VPN_AUTH_TAG] (its notification). */
        const val EXTRA_VPN_AUTH = "openVpnAuth"

        /** The endpoint whose sign-in prompt to open (the View activity's extra key, kept for pending notifications). */
        const val EXTRA_VPN_AUTH_TAG = "endpointTag"

        /** The notification's switch action: the picker, then back out of the app. */
        fun switchIntent(context: android.content.Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_SWITCH, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

        /** The update notifications' tap target. */
        fun updateIntent(context: android.content.Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

        /** The launcher scan shortcut's target. */
        fun scanIntent(context: android.content.Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_SCAN, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

        /** The VPN sign-in notification's tap target. */
        fun vpnAuthIntent(context: android.content.Context, tag: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_VPN_AUTH, true)
                .putExtra(EXTRA_VPN_AUTH_TAG, tag)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    }
}
