package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.theme.COUITheme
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
    ShellTab.Home -> COUIIcons.Home
    ShellTab.Profiles -> COUIIcons.GridView
    ShellTab.Subscriptions -> COUIIcons.Refresh
    ShellTab.Settings -> COUIIcons.Settings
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
    vpnDenied: Boolean = false,
    onDismissVpnDenied: () -> Unit = {},
    modifier: Modifier = Modifier,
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
private fun ShellRail(selected: Int, onSelect: (Int) -> Unit) {
    val colors = COUITheme.colorScheme
    Column(
        modifier = Modifier
            .width(92.dp)
            .fillMaxHeight()
            .background(colors.backgroundWithCard)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ShellTab.entries.forEachIndexed { index, tab ->
            val active = selected == index
            Surface(
                onClick = { onSelect(index) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = if (active) colors.secondaryContainer else Color.Transparent,
                contentColor = if (active) colors.primary else colors.labelSecondary,
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = tabIcon(tab),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(tab.labelRes),
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
