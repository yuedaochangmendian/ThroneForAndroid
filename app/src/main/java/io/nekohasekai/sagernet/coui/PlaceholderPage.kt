package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.EmptyState

/** A page still being ported: the COUI empty state under the page's own top bar. */
@Composable
fun PlaceholderPage(title: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    CouiPageScaffold(
        title = title,
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
    ) { scope ->
        Box(Modifier.fillMaxSize().padding(scope.contentPadding), contentAlignment = Alignment.Center) {
            EmptyState(title = title, subtitle = "…")
        }
    }
}
