@file:OptIn(ExperimentalScrollBarApi::class)

package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.FabPosition
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.PullToRefresh
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.ToolbarPosition
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.glowScrollOffsetPx
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurProvider
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import io.nekohasekai.sagernet.R

/** The top bar layouts a [CouiPageScaffold] can use. */
enum class CouiTopBarStyle {
    /** A collapsing large title; with `wide = true` the pinned small bar of wide windows. */
    Large,

    /** Always the pinned small bar. */
    Small,

    /** The ColorOS Settings home bar: 116dp tall, 40sp title, 24dp / 18dp margins. */
    SettingsHome,
}

/** What page content needs to lay out under the page chrome. */
@Stable
class CouiPageContentScope(
    val contentPadding: PaddingValues,
    val scrollBehavior: ScrollBehavior,
    val backdrop: LayerBackdrop?,
)

/** The scroll modifiers every page list uses: scroll-end haptic, COUI over-scroll, top bar nested scroll. */
fun Modifier.couiPageScroll(scope: CouiPageContentScope): Modifier = this
    .scrollEndHaptic()
    .overScrollVertical()
    .nestedScroll(scope.scrollBehavior.nestedScrollConnection)
    .fillMaxHeight()

/** Whether the window is wide enough for the pinned small top bar: 840dp, or 600dp in landscape. */
@Composable
fun isWideWindow(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) {
        val width = size.width.toDp()
        val height = size.height.toDp()
        width >= 840.dp || (width >= 600.dp && height < width)
    }
}

/**
 * A COUI page: top bar with the COUI 17 glow, the page recorded into [LocalPageBackdrop] (so
 * overlays blur it), and bar / FAB / toolbar slots that get the page as their material backdrop.
 */
@Composable
fun CouiPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    topBarContainer: @Composable (topBar: @Composable () -> Unit) -> Unit = { topBar -> topBar() },
    topBarSearchState: TopAppBarSearchState? = null,
    snackbarHostState: SnackbarHostState? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    floatingToolbar: @Composable () -> Unit = {},
    floatingToolbarPosition: ToolbarPosition = ToolbarPosition.BottomCenter,
    overlays: @Composable () -> Unit = {},
    content: @Composable (CouiPageContentScope) -> Unit,
) {
    val backdrop = rememberPageBackdrop()
    val scrollBehavior = COUIScrollBehavior()
    val materialBackdrop = rememberMaterialBackdropProvider(backdrop)
    val popupBlur = rememberPopupMaterialBlur(backdrop)
    Scaffold(
        modifier = modifier,
        topBar = {
            // The bar sits above the page recording, so it may sample the page backdrop — but never
            // its own layer: the recording wraps the page content only, not the scrollable chrome.
            CouiBackdropProvider(backdrop, materialBackdrop, popupBlur) {
                topBarContainer {
                    CouiPageTopBar(
                        title = title,
                        scrollBehavior = scrollBehavior,
                        backdrop = backdrop,
                        subtitle = subtitle,
                        onBack = onBack,
                        style = topBarStyle,
                        wide = wide,
                        actions = actions,
                        searchState = topBarSearchState,
                        bottomContent = topBarBottomContent,
                    )
                }
            }
        },
        bottomBar = {
            CouiBackdropProvider(backdrop, materialBackdrop, popupBlur) { bottomBar() }
        },
        floatingActionButton = {
            CouiBackdropProvider(backdrop, materialBackdrop, popupBlur) { floatingActionButton() }
        },
        floatingActionButtonPosition = floatingActionButtonPosition,
        floatingToolbar = {
            CouiBackdropProvider(backdrop, materialBackdrop, popupBlur) { floatingToolbar() }
        },
        floatingToolbarPosition = floatingToolbarPosition,
        snackbarHost = {
            if (snackbarHostState != null) {
                CouiBackdropProvider(backdrop, materialBackdrop, popupBlur) {
                    SnackbarHost(state = snackbarHostState)
                }
            }
        },
    ) { innerPadding ->
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val padding = remember(innerPadding, navBottom) {
            PageContentPadding(innerPadding, navBottom)
        }
        val scope = remember(padding, scrollBehavior, backdrop) {
            CouiPageContentScope(padding, scrollBehavior, backdrop)
        }
        Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
            CompositionLocalProvider(
                // The recording must not expose its own backdrop to its content: a component that
                // blurs the backdrop it is recorded into samples itself (a native stack overflow).
                // Dialogs live in `overlays` below, beside the recording, and get the backdrop there.
                LocalPageBackdrop provides null,
                LocalPopupMaterialBlur provides popupBlur,
                // Nothing inside the recording may sample it: a component that blurs the backdrop it is
                // recorded into makes its render node draw itself, and hwui's prepareTreeImpl then recurses
                // until the RenderThread stack overflows (a native SIGSEGV, no Java stack). The bars above are
                // siblings of the recording, so they keep the provider; the page's own rows must not have it.
                LocalMaterialBackdrop provides null,
            ) {
                // Keep the IME inset in the layout phase: reading WindowInsets.ime in composition
                // recomposed the whole page (and recreated contentPadding/backdrop state) on every
                // frame of the keyboard animation, which made the IME slide visibly janky.
                Box(Modifier.fillMaxSize().imePadding()) {
                    content(scope)
                }
            }
        }
        // Dialogs and sheets are siblings of the page recording (never inside it), so they may
        // sample the page backdrop for their panel blur without recursing into themselves.
        CompositionLocalProvider(
            LocalPageBackdrop provides backdrop,
            LocalMaterialBackdrop provides materialBackdrop,
            LocalPopupMaterialBlur provides popupBlur,
        ) {
            overlays()
        }
    }
}

/** Provides the page's backdrop locals to the chrome slots beside the page recording. */
@Composable
private fun CouiBackdropProvider(
    backdrop: LayerBackdrop?,
    materialBackdrop: MaterialBackdropProvider?,
    popupBlur: MaterialBlurProvider?,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalPageBackdrop provides backdrop,
        LocalMaterialBackdrop provides materialBackdrop,
        LocalPopupMaterialBlur provides popupBlur,
    ) { content() }
}

/** The page content padding: scaffold padding + 12dp top gap, plus navigation-bar bottom space. */
@Stable
private class PageContentPadding(
    private val innerPadding: PaddingValues,
    private val navBottom: Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = innerPadding.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp = innerPadding.calculateTopPadding() + 12.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = innerPadding.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding(): Dp =
        max(innerPadding.calculateBottomPadding(), navBottom)
}

/**
 * The scroll bar track avoids both the keyboard / navigation bar (already in [base]) and the shell's
 * floating bottom bar ([bottomInset]), so the thumb never runs under the floating bar.
 */
@Stable
private class ScrollBarTrackPadding(
    private val base: PaddingValues,
    private val bottomInset: Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = base.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp = base.calculateTopPadding()

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = base.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding(): Dp = max(base.calculateBottomPadding(), bottomInset)
}

/**
 * A [CouiPageScaffold] whose content is a lazy list with the page scroll behaviour and a scroll bar.
 *
 * @param overlays Dialogs and bottom sheets of the page, beside the list so they keep the page
 *   backdrop and are not disposed when a lazy item scrolls out of view.
 * @param onRefresh When set, the list is wrapped in the COUI [PullToRefresh] wired to the page's
 *   top bar; the caller owns the refreshing state through [isRefreshing].
 */
@Composable
fun CouiPage(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    listState: LazyListState = rememberLazyListState(),
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    bottomInset: Dp = 0.dp,
    overlays: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    CouiPageScaffold(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onBack = onBack,
        topBarStyle = topBarStyle,
        wide = wide,
        actions = actions,
        topBarBottomContent = topBarBottomContent,
        snackbarHostState = snackbarHostState,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        overlays = overlays,
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            val list = @Composable {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.couiPageScroll(scope),
                    contentPadding = scope.contentPadding,
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    content()
                    // One tail for every page: at least 32dp, or the shell's floating-bar inset plus a gap.
                    item(key = "coui_page_tail") { Spacer(Modifier.height(max(32.dp, bottomInset + 24.dp))) }
                }
            }
            if (onRefresh != null) {
                PullToRefresh(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefresh,
                    contentPadding = scope.contentPadding,
                    topAppBarScrollBehavior = scope.scrollBehavior,
                    refreshTexts = listOf(
                        stringResource(R.string.coui_pull_to_refresh),
                        stringResource(R.string.coui_release_to_refresh),
                        stringResource(R.string.coui_refreshing),
                        stringResource(R.string.coui_refreshed),
                    ),
                ) { list() }
            } else {
                list()
            }
            val trackPadding = remember(scope.contentPadding, bottomInset) {
                ScrollBarTrackPadding(scope.contentPadding, bottomInset)
            }
            VerticalScrollBar(
                adapter = rememberScrollBarAdapter(listState),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                trackPadding = trackPadding,
            )
        }
    }
}

/** The page top bar, with the COUI 17 condensed-light glow when the page is recorded into [backdrop]. */
@Composable
fun CouiPageTopBar(
    title: String,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    style: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    searchState: TopAppBarSearchState? = null,
    bottomContent: @Composable () -> Unit = {},
) {
    val colors = COUITheme.colorScheme
    val barColor = if (backdrop != null) Color.Transparent else colors.backgroundWithCard
    val glow: (@Composable BoxScope.() -> Unit)? = if (backdrop != null) {
        {
            TopAppBarGlow(
                backdrop = backdrop,
                scrollOffsetPx = scrollBehavior.glowScrollOffsetPx(),
                isDark = colors.isDark,
                baseColor = colors.backgroundWithCard,
                enabled = true,
            )
        }
    } else {
        null
    }
    val navigationIcon: @Composable () -> Unit = {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = COUIIcons.Back,
                    contentDescription = stringResource(R.string.navigation_back),
                    tint = colors.labelPrimary,
                )
            }
        }
    }
    if (style == CouiTopBarStyle.Small || (wide && style == CouiTopBarStyle.Large)) {
        SmallTopAppBar(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            color = barColor,
            scrollBehavior = scrollBehavior,
            glow = glow,
            navigationIcon = navigationIcon,
            actions = actions,
            bottomContent = bottomContent,
        )
    } else {
        val home = style == CouiTopBarStyle.SettingsHome
        TopAppBar(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            color = barColor,
            scrollBehavior = scrollBehavior,
            expandedHeight = if (home) 116.dp else TopAppBarDefaults.ExpandedHeight,
            largeTitleFontSize = if (home) 40.sp else TopAppBarDefaults.largeTitleFontSize(),
            titlePadding = if (home) 24.dp else Dp.Unspecified,
            largeTitleBottomMargin = if (home) 18.dp else Dp.Unspecified,
            fadeLargeTitleOnCollapse = home || searchState != null,
            glow = glow,
            navigationIcon = navigationIcon,
            actions = actions,
            searchState = searchState,
            bottomContent = bottomContent,
        )
    }
}
