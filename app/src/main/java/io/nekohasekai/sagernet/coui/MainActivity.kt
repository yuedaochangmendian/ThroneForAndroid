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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import io.nekohasekai.sagernet.ui.VpnAuthActivity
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
        if (denied) Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_SHORT).show()
    }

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
        Scaffold(contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)) { _ ->
            NavDisplay(navController = nav) {
                entry<Route.Home> {
                    HomePage(
                        onProfiles = { nav.push(Route.Profiles) },
                        onGroups = { nav.push(Route.Groups) },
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
                                }
                            )
                        },
                        onStartRequest = { startFromUi() },
                    )
                }
                entry<Route.Profiles> {
                    ProfilesPage(
                        onBack = { nav.pop() },
                        onEdit = { nav.push(Route.ProfileEdit(it.id, it.type)) },
                        onAdd = { nav.push(Route.ProfileEdit(0L, "")) },
                        onGroups = { nav.push(Route.Groups) },
                    )
                }
                entry<Route.Groups> {
                    GroupsPage(
                        onBack = { nav.pop() },
                        onEditGroup = { nav.push(Route.GroupEdit(it)) },
                        onAddSubscription = { pendingAddSubscription = true },
                    )
                }
                entry<Route.Graphs> { PlaceholderPage(stringResource(R.string.live_graphs), onBack = { nav.pop() }) }
                entry<Route.Logs> { PlaceholderPage(stringResource(R.string.menu_log), onBack = { nav.pop() }) }
                entry<Route.Dashboard> { PlaceholderPage(stringResource(R.string.menu_dashboard), onBack = { nav.pop() }) }
                entry<Route.Diagnostics> { PlaceholderPage(stringResource(R.string.settings_diagnostics), onBack = { nav.pop() }) }
                entry<Route.Update> { PlaceholderPage(stringResource(R.string.update_check), onBack = { nav.pop() }) }
                entry<Route.General> { PlaceholderPage(stringResource(R.string.settings_general), onBack = { nav.pop() }) }
                entry<Route.Appearance> { PlaceholderPage(stringResource(R.string.settings_appearance), onBack = { nav.pop() }) }
                entry<Route.Inbound> { PlaceholderPage(stringResource(R.string.settings_inbound), onBack = { nav.pop() }) }
                entry<Route.Tun> { PlaceholderPage(stringResource(R.string.settings_tun), onBack = { nav.pop() }) }
                entry<Route.RoutingSettings> { PlaceholderPage(stringResource(R.string.settings_routing), onBack = { nav.pop() }) }
                entry<Route.Dns> { PlaceholderPage(stringResource(R.string.settings_dns), onBack = { nav.pop() }) }
                entry<Route.DnsAdvanced> { PlaceholderPage(stringResource(R.string.settings_dns), onBack = { nav.pop() }) }
                entry<Route.Presets> { PlaceholderPage(stringResource(R.string.settings_presets), onBack = { nav.pop() }) }
                entry<Route.Testing> { PlaceholderPage(stringResource(R.string.settings_testing), onBack = { nav.pop() }) }
                entry<Route.Subscriptions> { PlaceholderPage(stringResource(R.string.subscriptions), onBack = { nav.pop() }) }
                entry<Route.Core> { PlaceholderPage(stringResource(R.string.settings_core), onBack = { nav.pop() }) }
                entry<Route.Warp> { PlaceholderPage("WARP", onBack = { nav.pop() }) }
                entry<Route.XrayGeo> { PlaceholderPage(stringResource(R.string.xray_geo_assets), onBack = { nav.pop() }) }
                entry<Route.Backup> { PlaceholderPage(stringResource(R.string.settings_backup), onBack = { nav.pop() }) }
                entry<Route.WebDav> { PlaceholderPage(stringResource(R.string.webdav_settings), onBack = { nav.pop() }) }
                entry<Route.About> { PlaceholderPage(stringResource(R.string.menu_about), onBack = { nav.pop() }) }
            }
        }
    }

    /** Wi-Fi rules of the selected profile's routing ask for location access once before a start from here. */
    private fun startFromUi() {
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
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.profile_import)
                .setMessage(getString(R.string.profile_import_message, profile.displayName()))
                .setPositiveButton(R.string.yes) { _, _ -> SubscribeFlows.importText(this@MainActivity, link) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    override fun onStart() {
        super.onStart()
        promptVpnSignIn()
    }

    private fun promptVpnSignIn() {
        val challenge = VpnAuthClient.unprompted() ?: return
        VpnAuthClient.markPrompted(challenge)
        startActivity(VpnAuthActivity.intent(this, challenge.tag))
    }

    companion object {
        const val EXTRA_IMPORT_TEXTS = "importTexts"
    }
}
