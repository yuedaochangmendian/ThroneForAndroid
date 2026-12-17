package io.nekohasekai.sagernet.coui.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * The one circular action button the editors' top bars share.
 *
 * A COUI [IconButton] is already a 40dp circle (IconButtonDefaults: min 40dp, corner radius half of it), so this is
 * only the icon and its tint: the same `labelPrimary` the Back/Delete buttons use, or a filled primary circle with
 * the `onPrimary` icon for the page's primary action (save / apply).
 *
 * A disabled button is never filled: the COUI IconButton keeps its background color when disabled, so the primary
 * fill would stay bright next to a dimmed icon. It falls back to the plain look with the `disable` tint instead.
 */
@Composable
fun CouiCircleAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    container: Boolean = false,
) {
    val colors = COUITheme.colorScheme
    val filled = container && enabled
    IconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        backgroundColor = if (filled) colors.primary else Color.Unspecified,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> colors.disable
                filled -> colors.onPrimary
                else -> colors.labelPrimary
            },
        )
    }
}
