package io.nekohasekai.sagernet.coui

import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ui.test.TestSessionClient

/**
 * The floating start capsule above the bottom navigation bar, shown on every shell tab: the
 * connection switch on the left, the selected profile (or the current group) in the middle and the
 * profile's latency on the right. Tapping the pill anywhere but the switch starts a URL test — of the
 * running connection when the service is up, otherwise of the selected profile.
 *
 * The latency shown here is re-read from the profile row whenever [TestSessionClient] reports a
 * result: :bg persists results to `ProxyEntity.latency` without bumping the Compose data version.
 */
@Composable
fun StartCapsule(onStartRequest: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state = rememberServiceState()
    val dataVersion = rememberDataVersion()
    val testState by TestSessionClient.state.collectAsStateWithLifecycle()

    // A session publishes only through its own StateFlow (the database write does not bump
    // ServiceBridge.dataVersion), so results are picked up by re-reading on every transition.
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(testState.session, testState.done, testState.running) { revision++ }

    val selectedId = remember(dataVersion) { DataStore.selectedProxy }
    val profile = remember(selectedId, dataVersion, revision) {
        runCatching { ProfileManager.getProfile(selectedId) }.getOrNull()
    }
    val groupName = remember(dataVersion, revision) {
        runCatching { GroupRepo.current().displayName() }.getOrNull()
    }
    val title = profile?.displayName()?.takeIf { it.isNotBlank() } ?: groupName.orEmpty()

    val colors = COUITheme.colorScheme
    val backdrop = LocalMaterialBackdrop.current
    val shape = remember { RoundedCornerShape(COUIRoundCorner.Full) }
    // The same view-blur the floating navigation bar uses, so both capsules read as one family.
    val blur = remember(backdrop, shape) {
        backdrop?.materialBackdrop(FloatingNavigationBarDefaults.backdropSpec(true), shape) ?: Modifier
    }

    val onTap: () -> Unit = {
        when {
            state.canStop -> if (!TestSessionClient.startCurrent(TestSpec.KIND_URL)) {
                Toast.makeText(context, R.string.test_panel_failure_busy, Toast.LENGTH_SHORT).show()
            }

            selectedId <= 0L -> Toast.makeText(context, R.string.select_profile, Toast.LENGTH_SHORT).show()

            else -> {
                val groupId = runCatching { ProfileManager.getProfile(selectedId)?.groupId ?: 0L }
                    .getOrDefault(0L)
                if (!TestSessionClient.startProfiles(TestSpec.KIND_URL, listOf(selectedId), groupId)) {
                    Toast.makeText(context, R.string.test_panel_failure_busy, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Surface(
        onClick = onTap,
        modifier = modifier.then(blur),
        shape = shape,
        color = if (backdrop != null) colors.backgroundElevated.copy(alpha = 0.86f) else colors.backgroundElevated,
        contentColor = colors.labelPrimary,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(
                checked = state.canStop,
                onCheckedChange = { on -> if (on) onStartRequest() else ServiceBridge.stop() },
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = latencyText(profile?.latency ?: 0, testState.running),
                fontSize = 13.sp,
                color = colors.labelSecondary,
                maxLines = 1,
            )
        }
    }
}

/** The latency column: the profile summary's wording, or the testing hint while a session runs. */
@Composable
private fun latencyText(latency: Int, testing: Boolean): String {
    val context = LocalContext.current
    if (testing) return stringResource(R.string.connection_test_testing)
    return when {
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> context.getString(R.string.test_connect_ok)
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> context.getString(R.string.test_unknown)
        latency < 0 -> context.getString(R.string.unavailable)
        latency > 0 -> "$latency ms"
        else -> "—"
    }
}
