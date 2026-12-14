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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
 * The app shell: four tabs as pages of a horizontal pager (finger-swipe switches tabs and the floating
 * capsule follows), the COUI floating navigation bar over them on phones, a side rail on wide windows.
 * Pushed sub-pages stay on the nav stack above this shell and pop back to the same tab.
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
) {
    val wide = isWideWindow()
    val pagerState = rememberPagerState { ShellTab.entries.size }
    val current = pagerState.currentPage
    val scope = rememberCoroutineScope()

    val backdrop = rememberPageBackdrop()
    val materialBackdrop = rememberMaterialBackdropProvider(backdrop)
    // The pages' tail spacer: the phone bar is 56dp tall between 16dp outside paddings, and the
    // start capsule floats 8dp above it; wide windows only carry the capsule (56dp + 16dp gap).
    val bottomInset = if (wide) 88.dp else 160.dp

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
                        )
                    }
                }
                // The bar is 56dp between 16dp outside paddings; 96dp clears it with an 8dp gap.
                StartCapsule(
                    onStartRequest = onStartRequest,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 96.dp),
                )
            } else {
                // Wide: the capsule floats over the content's bottom, centred on the content column
                // (the rail takes the left 92dp).
                StartCapsule(
                    onStartRequest = onStartRequest,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp)
                        .widthIn(max = 480.dp)
                        .offset(x = 46.dp),
                )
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
