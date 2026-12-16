package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.NavigationRail
import io.github.suqi8.coui.kmp.basic.NavigationRailItem
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.GridViewFill
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.SettingsFill
import io.github.suqi8.coui.kmp.icon.extended.Update
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.group.SubscriptionClient
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** The four shell tabs; each is a page of the [HorizontalPager] behind the floating bar. */
enum class ShellTab(val labelRes: Int) {
    Home(R.string.menu_home),
    Profiles(R.string.menu_configuration),
    Subscriptions(R.string.subscriptions),
    Settings(R.string.settings),
}

private fun tabIcon(tab: ShellTab): ImageVector = when (tab) {
    ShellTab.Home -> NavHomeOutline
    ShellTab.Profiles -> COUIIcons.GridView
    ShellTab.Subscriptions -> COUIIcons.Refresh
    ShellTab.Settings -> COUIIcons.Settings
}

/** ColorOS 17 pairs an outline tab icon with a filled selected one. */
private fun tabSelectedIcon(tab: ShellTab): ImageVector = when (tab) {
    ShellTab.Home -> COUIIcons.Home
    ShellTab.Profiles -> COUIIcons.GridViewFill
    ShellTab.Subscriptions -> COUIIcons.Update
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
    vpnDenied: Boolean = false,
    onDismissVpnDenied: () -> Unit = {},
) {
    val wide = isWideWindow()
    val pagerState = rememberPagerState { ShellTab.entries.size }
    val current = pagerState.currentPage
    val scope = rememberCoroutineScope()
    // The subscription queue feeds the 订阅 tab's badge: a red dot while anything is queued or running.
    val queueStates by SubscriptionClient.states.collectAsStateWithLifecycle()

    val backdrop = rememberPageBackdrop()
    val materialBackdrop = rememberMaterialBackdropProvider(backdrop)
    // The pages' tail spacer: the phone bar is 56dp tall between 16dp outside paddings, so 96dp
    // clears it with an 8dp gap. Wide windows have no floating bar, so no tail inset.
    val bottomInset = if (wide) 0.dp else 96.dp

    CompositionLocalProvider(
        LocalPageBackdrop provides backdrop,
        LocalMaterialBackdrop provides materialBackdrop,
    ) {
        Box(modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    ShellRail(
                        selected = current,
                        hasBadge = queueStates.isNotEmpty(),
                        onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        when (ShellTab.entries[page]) {
                            ShellTab.Home -> HomeTabPage(
                                onTools = onTools,
                                onStartRequest = onStartRequest,
                                vpnDenied = vpnDenied,
                                onDismissVpnDenied = onDismissVpnDenied,
                                bottomInset = bottomInset,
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
                            )
                            ShellTab.Subscriptions -> SubscriptionsPage(
                                onEditGroup = onEditGroup,
                                onAddSubscription = onAddSubscription,
                                bottomInset = bottomInset,
                            )
                            ShellTab.Settings -> SettingsTabPage(
                                onSettings = onSettings,
                                onOpenProfiles = {
                                    scope.launch { pagerState.animateScrollToPage(ShellTab.Profiles.ordinal) }
                                },
                                bottomInset = bottomInset,
                            )
                        }
                    }
                }
            }
            if (!wide) {
                FloatingNavigationBar(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    materialEffect = materialBackdrop != null,
                ) {
                    ShellTab.entries.forEachIndexed { index, tab ->
                        FloatingNavigationBarItem(
                            selected = current == index,
                            onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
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
