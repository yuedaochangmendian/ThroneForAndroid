package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import io.nekohasekai.sagernet.coui.kit.IconButton

/**
 * The one circular action button the editors' top bars share: a 44dp circle with the host COUI
 * feedback. The primary action (save / apply) uses the filled accent circle; disabled buttons stay
 * plain with the dimmed content color.
 */
@Composable
fun CouiCircleAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    container: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = CouiPageDefaults.themeColors()
    val filled = container && enabled
    IconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        backgroundColor = if (filled) colors.accent else Color.Unspecified,
    ) {
        Icon(
            modifier = Modifier.size(22.dp),
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> colors.disabled
                filled -> Color.White
                else -> colors.title
            },
        )
    }
}
