package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.ProxyEntity
import moe.matsuri.nb4a.Protocols.genFriendlyMsg

/**
 * The node row's latency capsule (the reference list's right-hand pill): the measured ms banded
 * green / yellow / red, a failure as the short unavailable label on a muted red capsule, an untested
 * node as a dash. While the node's test is in flight the capsule spins instead. Tapping it re-tests
 * just this node, so a failed row can be retried in place; a failed pill also toasts the friendly
 * error text, which is too long to live inside the capsule without squeezing the node name.
 */
@Composable
fun LatencyPill(
    latency: Int,
    error: String?,
    testing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = COUITheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    val container: Color
    val content: Color
    val label: String
    // The friendly failure wording for the toast; null unless this is a failed result.
    val failureDetail: String?
    when {
        testing -> {
            container = colors.cardBackground
            content = colors.labelSecondary
            label = ""
            failureDetail = null
        }
        latency > 0 -> {
            when {
                latency < 200 -> {
                    container = colors.containerGreen
                    content = colors.green
                }
                latency < 500 -> {
                    container = colors.containerYellow
                    content = colors.yellow
                }
                else -> {
                    container = colors.containerRed
                    content = colors.red
                }
            }
            label = "$latency ms"
            failureDetail = null
        }
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> {
            container = colors.containerGreen
            content = colors.green
            label = stringResource(R.string.test_connect_ok)
            failureDetail = null
        }
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> {
            container = colors.cardBackground
            content = colors.labelSecondary
            label = stringResource(R.string.test_unknown)
            failureDetail = null
        }
        latency < 0 -> {
            container = colors.containerRed
            content = colors.red
            label = stringResource(R.string.unavailable)
            failureDetail = error?.takeIf { it.isNotEmpty() }?.let(::genFriendlyMsg) ?: label
        }
        else -> {
            container = colors.cardBackground
            content = colors.labelSecondary
            label = "—"
            failureDetail = null
        }
    }
    Box(
        modifier = modifier
            .background(container, shape)
            .clickable(interactionSource = null, indication = null) {
                failureDetail?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                onClick()
            }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (testing) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            // bodyS (13sp): the row's end slot has an 80dp floor, and the default bodyXL would clip
            // the longer labels ("Unavailable", "Connect OK") on rows with a long subtitle.
            Text(text = label, color = content, maxLines = 1, style = COUITheme.textStyles.bodyS)
        }
    }
}

/** The selected node's outline: the reference list marks the current row with a primary stroke, not a radio. */
@Composable
fun Modifier.selectedNodeOutline(selected: Boolean): Modifier =
    if (selected) {
        this.border(1.5.dp, COUITheme.colorScheme.primary, RoundedCornerShape(12.dp))
    } else {
        this
    }
