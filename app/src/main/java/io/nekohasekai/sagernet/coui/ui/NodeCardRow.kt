package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.RadioButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.Colors
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.matsuri.Protocols

/** Shared latency colouring: green under 100 ms, orange 100–299 ms, red from 300 ms or failed. */
internal fun latencyColorFor(latency: Int, colors: Colors): Color = when {
    latency == ProxyEntity.LATENCY_CONNECT_ONLY -> colors.green
    latency == ProxyEntity.LATENCY_INCONCLUSIVE -> colors.labelSecondary
    latency in 1..99 -> colors.green
    latency in 100..299 -> colors.orange
    latency >= 300 || latency < 0 -> colors.red
    else -> colors.labelSecondary
}

/**
 * A node row: the profile name on the first line and the protocol with its latency on the second.
 * The latency value is tinted by range (green / orange / red); special results stay neutral.
 * With [showTestError] a failed latency shows the profile's friendly test error instead of the generic
 * unavailable label.
 */
@Composable
fun NodeCardRow(
    profile: ProxyEntity,
    selected: Boolean,
    running: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    showTestError: Boolean = false,
) {
    val colors = COUITheme.colorScheme
    val latency = profile.latency
    val errorDetail = if (showTestError && latency < 0 &&
        latency != ProxyEntity.LATENCY_CONNECT_ONLY && latency != ProxyEntity.LATENCY_INCONCLUSIVE
    ) {
        profile.testError?.takeIf { it.isNotEmpty() }?.let(Protocols::genFriendlyMsg)
    } else {
        null
    }
    val latencyText = when {
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> stringResource(R.string.test_connect_ok)
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> stringResource(R.string.test_unknown)
        latency < 0 -> errorDetail ?: stringResource(R.string.unavailable)
        latency > 0 -> "$latency ms"
        else -> "—"
    }
    val latencyColor = latencyColorFor(latency, colors)
    BasicComponent(
        modifier = modifier,
        selected = selected,
        role = Role.RadioButton,
        onClick = onClick,
        startAction = {
            RadioButton(
                selected = selected,
                onClick = null,
            )
        },
        endActions = if (onEdit != null || onMore != null) {
            {
                if (onMore != null) {
                    IconButton(onClick = onMore) {
                        Icon(
                            imageVector = COUIIcons.More,
                            contentDescription = stringResource(R.string.coui_more),
                        )
                    }
                }
                if (onEdit != null) {
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = COUIIcons.Edit,
                            contentDescription = stringResource(R.string.edit),
                        )
                    }
                }
            }
        } else {
            null
        },
    ) {
        Text(
            text = profile.displayName(),
            style = COUITheme.textStyles.headlineXS,
            color = colors.labelPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = profile.displayType(),
                style = COUITheme.textStyles.bodyS,
                color = colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = latencyText,
                style = COUITheme.textStyles.bodyS,
                color = latencyColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (errorDetail != null) Modifier.weight(1f, fill = false) else Modifier,
            )
            if (running) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = COUIIcons.Play,
                    contentDescription = stringResource(R.string.zz_ui_running_profile),
                    tint = colors.primary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}
