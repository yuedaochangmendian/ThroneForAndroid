package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Scaffold
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.CouiNavigationBarDefaults
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.ApiGate
import io.nekohasekai.sagernet.coui.kit.KitColors
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.LocalCouiBlurEnabled
import io.nekohasekai.sagernet.coui.kit.rememberKitFloatingRenderer
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.group.SubscriptionClient
import kotlinx.coroutines.launch

/** The four shell tabs; each is a page of the [HorizontalPager] behind the bottom bar. */
enum class ShellTab(val labelRes: Int) {
    Home(R.string.menu_home),
    Profiles(R.string.menu_configuration),
    Subscriptions(R.string.nav_subscriptions),
    Settings(R.string.settings),
}

private fun tabIcon(tab: ShellTab): ImageVector = when (tab) {
    ShellTab.Home -> KitIcons.Home
    ShellTab.Profiles -> KitIcons.Profiles
    ShellTab.Subscriptions -> KitIcons.Subscriptions
    ShellTab.Settings -> KitIcons.Settings
}

/**
 * The app shell: four tabs as pages of a horizontal pager, with the COUI [NavigationBar] in the
 * Scaffold bottom bar (so the page content is laid out above it instead of being covered), and a
 * side rail on wide windows. Pushed sub-pages stay on the nav stack above this shell.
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
    initialTab: Int = 0,
    onTabChanged: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val wide = isWideWindow()
    val pagerState = rememberPagerState(initialPage = initialTab.coerceIn(0, ShellTab.entries.lastIndex)) { ShellTab.entries.size }
    val current = pagerState.currentPage
    androidx.compose.runtime.LaunchedEffect(current) { onTabChanged(current) }
    val scope = rememberCoroutineScope()
    // The subscription queue feeds the 订阅 tab's badge: a red dot while anything is queued or running.
    val queueStates by SubscriptionClient.states.collectAsStateWithLifecycle()
    val hasQueueDot = queueStates.isNotEmpty()
    val selectTab: (Int) -> Unit = { index -> scope.launch { pagerState.animateScrollToPage(index) } }

    Scaffold(
        modifier = modifier,
        containerColor = CouiTheme.colorScheme.background,
        bottomBar = {
            if (!wide) {
                ShellDock(current = current, hasBadge = hasQueueDot, onSelect = selectTab)
            }
        },
    ) { padding ->
        val bottom = padding.calculateBottomPadding()
        Box(
            Modifier.fillMaxSize()
                .padding(bottom = bottom)
                .consumeWindowInsets(WindowInsets(bottom = bottom)),
        ) {
            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    ShellRail(selected = current, hasBadge = hasQueueDot, onSelect = selectTab)
                }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { page ->
                    when (ShellTab.entries[page]) {
                        ShellTab.Home -> HomeTabPage(
                            onTools = onTools,
                            onStartRequest = onStartRequest,
                            vpnDenied = vpnDenied,
                            onDismissVpnDenied = onDismissVpnDenied,
                        )
                        ShellTab.Profiles -> ProfilesPage(
                            onBack = null,
                            onEdit = onEditProfile,
                            onAdd = onAddProfile,
                            onImportClipboard = onImportClipboard,
                            onImportUrl = onImportUrl,
                            onImportFile = onImportFile,
                            onScan = onScan,
                        )
                        ShellTab.Subscriptions -> SubscriptionsPage(
                            onEditGroup = onEditGroup,
                            onAddSubscription = onAddSubscription,
                        )
                        ShellTab.Settings -> SettingsTabPage(
                            onSettings = onSettings,
                            onOpenProfiles = { selectTab(ShellTab.Profiles.ordinal) },
                        )
                    }
                }
            }
        }
    }
}

/** Phone dock: COUI NavigationBar on API 34+, host equivalent on older devices. */
@Composable
private fun ShellDock(current: Int, hasBadge: Boolean, onSelect: (Int) -> Unit) {
    val items = ShellTab.entries.map { tab ->
        CouiNavigationItem(title = stringResource(tab.labelRes), icon = tabIcon(tab))
    }
    if (ApiGate.isApi34) {
        val renderer = rememberKitFloatingRenderer()
        if (renderer != null) {
            val dark = CouiTheme.isDark
            val baseMaterial = CouiNavigationBarDefaults.material(dark)
            val material = if (LocalCouiBlurEnabled.current) baseMaterial else baseMaterial.copy(blurRadius = 0f)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val innerWidth = minOf(maxWidth - 32.dp, 464.dp)
                val menuWidth = (innerWidth - 136.dp).coerceAtLeast(0.dp)
                val itemWidth = ((menuWidth - 24.dp - 8.dp * 3) / 4).coerceAtLeast(0.dp)
                val badgeOffset = (itemWidth + 8.dp) * 0.5f + 10.dp
                Box(contentAlignment = Alignment.BottomCenter) {
                    NavigationBar(
                        items = items,
                        selectedIndex = current,
                        onSelection = onSelect,
                        renderer = renderer,
                        material = material,
                    )
                    if (hasBadge) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .offset(x = badgeOffset, y = -(60.dp))
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(KitColors.destructive()),
                        )
                    }
                }
            }
            return
        }
    }
    FallbackDock(current = current, hasBadge = hasBadge, onSelect = onSelect)
}

/** The host bottom bar used on API 31–33 or when the floating renderer cannot be created. */
@Composable
private fun FallbackDock(current: Int, hasBadge: Boolean, onSelect: (Int) -> Unit) {
    val colors = CouiPageDefaults.themeColors()
    val accent = CouiTheme.colorScheme.accent
    Row(
        Modifier.fillMaxWidth().background(CouiTheme.colorScheme.surface)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShellTab.entries.forEachIndexed { index, tab ->
            val selected = index == current
            val source = remember { MutableInteractionSource() }
            Column(
                Modifier.weight(1f).clip(CouiPageDefaults.shape)
                    .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
                    .couiButtonFeedback(CouiTheme.isDark, source, list = true)
                    .clickable(source, null, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = tabIcon(tab),
                        contentDescription = null,
                        tint = if (selected) accent else colors.summary,
                    )
                    if (hasBadge && tab == ShellTab.Subscriptions) {
                        Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-1).dp)
                                .size(7.dp).clip(CircleShape).background(KitColors.destructive()),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(tab.labelRes),
                    kind = CouiTextKind.GroupTitle,
                    color = if (selected) accent else colors.summary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The wide-window side rail: the same four tabs as vertical icon + label slots. */
@Composable
private fun ShellRail(selected: Int, hasBadge: Boolean, onSelect: (Int) -> Unit) {
    val colors = CouiPageDefaults.themeColors()
    val accent = CouiTheme.colorScheme.accent
    Column(
        modifier = Modifier
            .width(92.dp)
            .fillMaxHeight()
            .background(CouiTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ShellTab.entries.forEachIndexed { index, tab ->
            val active = selected == index
            val source = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier.fillMaxWidth()
                    .clip(CouiPageDefaults.shape)
                    .background(if (active) accent.copy(alpha = 0.14f) else Color.Transparent)
                    .couiButtonFeedback(CouiTheme.isDark, source, list = true)
                    .clickable(source, null, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = tabIcon(tab),
                        contentDescription = null,
                        tint = if (active) accent else colors.summary,
                    )
                    if (hasBadge && tab == ShellTab.Subscriptions) {
                        Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-1).dp)
                                .size(7.dp).clip(CircleShape).background(KitColors.destructive()),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(tab.labelRes),
                    kind = CouiTextKind.GroupTitle,
                    color = if (active) accent else colors.summary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
