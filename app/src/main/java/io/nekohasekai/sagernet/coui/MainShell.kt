package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarScrim
import io.github.suqi8.coui.kmp.basic.NavigationRail
import io.github.suqi8.coui.kmp.basic.NavigationRailItem
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Folder
import io.github.suqi8.coui.kmp.icon.extended.FolderFill
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.GridViewFill
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.SettingsFill
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.page.HomeTabPage
import io.nekohasekai.sagernet.coui.page.ProfilesPage
import io.nekohasekai.sagernet.coui.page.SettingsTabPage
import io.nekohasekai.sagernet.coui.page.SettingsTarget
import io.nekohasekai.sagernet.coui.page.SubscriptionsPage
import io.nekohasekai.sagernet.coui.page.ToolTarget
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.CouiHomeOutline
import io.nekohasekai.sagernet.coui.ui.rememberMaterialBackdropProvider
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.group.SubscriptionClient
import io.nekohasekai.sagernet.R
import kotlin.math.abs
import kotlinx.coroutines.launch

/** The four shell tabs; each is a page of the [HorizontalPager] behind the floating bar. */
enum class ShellTab(val labelRes: Int) {
    Home(R.string.menu_home),
    Profiles(R.string.menu_configuration),
    Subscriptions(R.string.subscriptions),
    Settings(R.string.settings),
}

private fun tabIcon(tab: ShellTab): ImageVector = when (tab) {
    ShellTab.Home -> CouiHomeOutline
    ShellTab.Profiles -> COUIIcons.GridView
    ShellTab.Subscriptions -> COUIIcons.Folder
    ShellTab.Settings -> COUIIcons.Settings
}

/** ColorOS 17 pairs an outline tab icon with a filled selected one. */
private fun tabSelectedIcon(tab: ShellTab): ImageVector = when (tab) {
    ShellTab.Home -> COUIIcons.Home
    ShellTab.Profiles -> COUIIcons.GridViewFill
    ShellTab.Subscriptions -> COUIIcons.FolderFill
    ShellTab.Settings -> COUIIcons.SettingsFill
}

/**
 * The app shell: four tabs as pages of a horizontal pager (finger-swipe switches tabs and the
 * floating navigation bar follows), the COUI floating navigation bar over them on phones, a side rail
 * on wide windows. Pushed sub-pages stay on the nav stack above this shell and pop back to the same
 * tab. The connection card lives in the home page itself.
 */
@Composable
fun MainShell(
    onStartRequest: () -> Unit,
    onTools: (ToolTarget) -> Unit,
    onSettings: (SettingsTarget) -> Unit,
    onEditProfile: (ProxyEntity) -> Unit,
    onAddProfile: () -> Unit,
    onImportClipboard: () -> Unit,
    onImportUrl: () -> Unit,
    onImportFile: () -> Unit,
    onScan: () -> Unit,
    onEditGroup: (Long) -> Unit,
    onAddSubscription: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTestPanel: () -> Unit = {},
    onOpenServiceChecks: () -> Unit = {},
    vpnDenied: Boolean = false,
    onDismissVpnDenied: () -> Unit = {},
) {
    val wide = isWideWindow()
    val pagerState = rememberPagerState { ShellTab.entries.size }
    val current = pagerState.currentPage
    // During a swipe currentPage flips halfway; only the settled page owns the live graph polling
    // (an offscreen page keeps its last displayed values and does not poll).
    val settledPage = pagerState.settledPage
    val scope = rememberCoroutineScope()
    // Adjacent tabs slide; a far jump swaps straight to the target so the pager does not compose
    // and discard every intermediate tab mid-animation. The floating bar still animates its own
    // selected capsule.
    fun selectTab(index: Int) {
        scope.launch {
            if (abs(index - pagerState.currentPage) <= 1) {
                pagerState.animateScrollToPage(index)
            } else {
                pagerState.scrollToPage(index)
            }
        }
    }
    // The subscription queue feeds the 订阅 tab's badge: a red dot while anything is queued or running.
    val queueStates by SubscriptionClient.states.collectAsStateWithLifecycle()

    // Each tab page records its own full-screen backdrop. Hand those backdrops to the floating bar
    // instead of recording the whole pager in an outer layer on top: nesting the two layers made
    // every frame draw the active page twice per layer, which showed as stutter on tab switches.
    // One independent state per tab avoids invalidating the whole shell when a single tab registers.
    val tabBackdrops = remember { Array(ShellTab.entries.size) { mutableStateOf<LayerBackdrop?>(null) } }
    val backdropSinks: List<(LayerBackdrop?) -> Unit> = remember(tabBackdrops) {
        tabBackdrops.indices.map { index ->
            { value: LayerBackdrop? -> tabBackdrops[index].value = value }
        }
    }
    val activeBackdrop = tabBackdrops.getOrNull(current)?.value
    // Keep the last active page backdrop across the frame where the newly selected page has yet to
    // register its own, so the floating bar's material does not lose its provider and flash opaque.
    var lastBackdrop by remember { mutableStateOf<LayerBackdrop?>(null) }
    LaunchedEffect(activeBackdrop) { if (activeBackdrop != null) lastBackdrop = activeBackdrop }
    val barBackdrop = activeBackdrop ?: lastBackdrop
    val materialBackdrop = rememberMaterialBackdropProvider(barBackdrop)
    // The bar's glass effect must use exactly the provider above: with no provider a true flag makes
    // it render an opaque/blank material instead of falling back cleanly.
    val materialEffect = materialBackdrop != null
    // The pages' tail spacer: the phone bar is 56dp tall between 16dp outside paddings, so 96dp
    // clears it with an 8dp gap. Wide windows have no floating bar, so no tail inset.
    val bottomInset = if (wide) 0.dp else 96.dp

    Box(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                ShellRail(
                    selected = current,
                    hasBadge = queueStates.isNotEmpty(),
                    onSelect = { index -> selectTab(index) },
                )
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                ) { page ->
                    // Wide windows have the side rail and no floating bar; no page backdrop handoff.
                    val onBackdrop = if (wide) null else backdropSinks.getOrNull(page)
                    when (ShellTab.entries[page]) {
                        ShellTab.Home -> HomeTabPage(
                            onTools = onTools,
                            onStartRequest = onStartRequest,
                            vpnDenied = vpnDenied,
                            onDismissVpnDenied = onDismissVpnDenied,
                            bottomInset = bottomInset,
                            active = settledPage == page,
                            onBackdrop = onBackdrop,
                        )
                        ShellTab.Profiles -> ProfilesPage(
                            onBack = null,
                            onEdit = onEditProfile,
                            onAdd = onAddProfile,
                            onImportClipboard = onImportClipboard,
                            onImportUrl = onImportUrl,
                            onImportFile = onImportFile,
                            onScan = onScan,
                            bottomInset = bottomInset,
                            onBackdrop = onBackdrop,
                            onOpenTestPanel = onOpenTestPanel,
                            onOpenServiceChecks = onOpenServiceChecks,
                        )
                        ShellTab.Subscriptions -> SubscriptionsPage(
                            onEditGroup = onEditGroup,
                            onAddSubscription = onAddSubscription,
                            bottomInset = bottomInset,
                            onBackdrop = onBackdrop,
                        )
                        ShellTab.Settings -> SettingsTabPage(
                            onSettings = onSettings,
                            onOpenProfiles = { selectTab(ShellTab.Profiles.ordinal) },
                            onOpenProfile = onEditProfile,
                            bottomInset = bottomInset,
                            onBackdrop = onBackdrop,
                        )
                    }
                }
            }
        }
        if (!wide) {
            FloatingNavigationBarScrim(Modifier.align(Alignment.BottomCenter), COUITheme.colorScheme.background)
            CompositionLocalProvider(LocalMaterialBackdrop provides materialBackdrop) {
                FloatingNavigationBar(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    materialEffect = materialEffect,
                ) {
                    ShellTab.entries.forEachIndexed { index, tab ->
                        FloatingNavigationBarItem(
                            selected = current == index,
                            onClick = { selectTab(index) },
                            icon = tabIcon(tab),
                            selectedIcon = tabSelectedIcon(tab),
                            label = stringResource(tab.labelRes),
                            badge = if (tab == ShellTab.Subscriptions && queueStates.isNotEmpty()) 0 else null,
                        )
                    }
                }
            }
        }
    }
}

/** The wide-window side rail: the same four tabs as vertical icon + label slots. */
@Composable
private fun ShellRail(selected: Int, hasBadge: Boolean, onSelect: (Int) -> Unit) {
    NavigationRail {
        ShellTab.entries.forEachIndexed { index, tab ->
            NavigationRailItem(
                selected = selected == index,
                onClick = { onSelect(index) },
                icon = if (selected == index) tabSelectedIcon(tab) else tabIcon(tab),
                label = stringResource(tab.labelRes),
                badge = if (tab == ShellTab.Subscriptions && hasBadge) 0 else null,
            )
        }
    }
}
