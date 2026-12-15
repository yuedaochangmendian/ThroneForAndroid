package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.Scaffold
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.rememberCouiTextStyle
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiTextStyle
import com.itos.coui.topappbar.CouiTopAppBarScrollBehavior
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.LargeTopAppBar
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.coui.kit.ApiGate
import io.nekohasekai.sagernet.coui.kit.IconButton
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.rememberKitStandaloneRenderer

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
    val scrollBehavior: CouiTopAppBarScrollBehavior,
)

/** The scroll modifiers every page list uses: COUI over-scroll and the top bar nested scroll. */
fun Modifier.couiPageScroll(scope: CouiPageContentScope): Modifier = this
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
 * A COUI page: COUI Scaffold + TopAppBar/LargeTopAppBar with the page body recorded into the
 * Scaffold backdrop (so top bars, bottom bars and FABs blur it), and window-source dialogs at root.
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
    snackbarHostState: SnackbarHostState? = null,
    listState: LazyListState? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (CouiPageContentScope) -> Unit,
) {
    val large = topBarStyle == CouiTopBarStyle.Large && !wide
    val scrollBehavior = if (large) {
        if (listState != null) CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(listState)
        else CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { false })
    } else {
        CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { false })
    }
    val topBar: @Composable () -> Unit = {
        CouiPageTopBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            style = topBarStyle,
            wide = wide,
            actions = actions,
            scrollBehavior = if (large) scrollBehavior else null,
            bottomContent = topBarBottomContent,
        )
    }
    Scaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        floatingActionButton = { floatingActionButton() },
        containerColor = CouiTheme.colorScheme.background,
    ) { innerPadding ->
        val density = LocalDensity.current
        val adjusted = remember(innerPadding, scrollBehavior, density, large) {
            if (large) scrollBehavior.state.contentPadding(innerPadding, density) else innerPadding
        }
        val padding = remember(adjusted) { PageContentPadding(adjusted) }
        val scope = remember(padding, scrollBehavior) { CouiPageContentScope(padding, scrollBehavior) }
        Box(Modifier.fillMaxSize().consumeWindowInsets(innerPadding)) {
            content(scope)
            if (snackbarHostState != null) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

private class PageContentPadding(private val inner: PaddingValues) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = inner.calculateLeftPadding(layoutDirection)
    override fun calculateTopPadding(): Dp = inner.calculateTopPadding() + 12.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = inner.calculateRightPadding(layoutDirection)
    override fun calculateBottomPadding(): Dp = inner.calculateBottomPadding()
}

/**
 * A [CouiPageScaffold] whose content is a lazy list with the page scroll behaviour and COUI overscroll.
 *
 * @param overlays Dialogs and bottom sheets of the page, beside the list so they stay composed.
 * @param onRefresh When set, the list is wrapped in a pull-to-refresh container; the caller owns
 *   the refreshing state through [isRefreshing].
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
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
        listState = listState,
        floatingActionButton = floatingActionButton,
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            val overscroll = rememberCouiOverscrollEffect()
            val list = @Composable {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.couiPageScroll(scope),
                    contentPadding = scope.contentPadding,
                    overscrollEffect = overscroll,
                ) {
                    content()
                    item(key = "coui_page_tail") { Spacer(Modifier.height(24.dp)) }
                }
            }
            if (onRefresh != null) {
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                ) { list() }
            } else {
                list()
            }
            overlays()
        }
    }
}

/** The page top bar built from COUI TopAppBar / LargeTopAppBar with the shared back button. */
@Composable
fun CouiPageTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    style: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: CouiTopAppBarScrollBehavior? = null,
    bottomContent: @Composable () -> Unit = {},
) {
    val subtitleStyle = rememberCouiTextStyle(CouiTextKind.ItemSummary)
    val subtitleColor = CouiTheme.colorScheme.onSurfaceVariant
    val titleComposable: @Composable () -> Unit = {
        val titleStyle = LocalCouiTextStyle.current
        Column {
            BasicText(
                text = title,
                style = titleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                BasicText(
                    text = subtitle,
                    style = subtitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = { subtitleColor },
                )
            }
        }
    }
    val navigationIcon: @Composable () -> Unit = {
        if (onBack != null) {
            val backContentDescription = stringResource(R.string.navigation_back)
            if (ApiGate.isApi34) {
                val renderer = rememberKitStandaloneRenderer()
                if (renderer != null) {
                    TopAppBarButton(onClick = onBack, renderer = renderer) {
                        com.itos.coui.icon.Icon(
                            modifier = Modifier.size(24.dp),
                            imageVector = KitIcons.Back,
                            contentDescription = backContentDescription,
                        )
                    }
                } else {
                    IconButton(onClick = onBack) {
                        com.itos.coui.icon.Icon(
                            modifier = Modifier.size(24.dp),
                            imageVector = KitIcons.Back,
                            contentDescription = backContentDescription,
                        )
                    }
                }
            } else {
                IconButton(onClick = onBack) {
                    com.itos.coui.icon.Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = KitIcons.Back,
                        contentDescription = backContentDescription,
                    )
                }
            }
        }
    }
    val bar: @Composable () -> Unit = {
        val large = style != CouiTopBarStyle.Small && !wide
        if (large) {
            val expandedHeight = if (style == CouiTopBarStyle.SettingsHome) 116.dp else CouiTopAppBarDefaults.expandedHeight
            LargeTopAppBar(
                modifier = modifier,
                title = titleComposable,
                navigationIcon = navigationIcon,
                actions = actions,
                scrollBehavior = scrollBehavior,
                expandedHeight = expandedHeight,
                collapsedHeight = CouiTopAppBarDefaults.collapsedHeight,
            )
        } else {
            TopAppBar(
                modifier = modifier,
                title = titleComposable,
                navigationIcon = navigationIcon,
                actions = actions,
            )
        }
    }
    Column {
        bar()
        bottomContent()
    }
}
