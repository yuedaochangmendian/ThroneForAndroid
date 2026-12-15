package io.nekohasekai.sagernet.coui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.itos.coui.icon.Icon
import com.itos.coui.layout.CouiPageDefaults
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.ChipTabRow
import io.nekohasekai.sagernet.coui.kit.EmptyState
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.RadioButtonPreference
import io.nekohasekai.sagernet.coui.kit.TagView
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity

/**
 * The notification's "switch profile" picker: the groups' members as radio rows, tap to switch through the same
 * [ServiceBridge.switchProfile] the profiles tab uses, then close. The View SwitchActivity's Compose replacement.
 */
@Composable
fun ProfileSelectPage(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = CouiPageDefaults.themeColors()
    val dataVersion = rememberDataVersion()
    val groups = remember(dataVersion) { GroupRepo.all() }
    var groupIndex by remember {
        mutableIntStateOf(groups.indexOfFirst { it.id == GroupRepo.currentId() }.coerceAtLeast(0))
    }
    val group = groups.getOrNull(groupIndex)
    val profiles = remember(dataVersion, group?.id) {
        group?.let { ProfileManager.members(it.id) } ?: emptyList()
    }
    val selectedId = remember(dataVersion) { DataStore.selectedProxy }
    val runningId = remember(dataVersion) { ProfileManager.runningProfileId() }

    CouiPage(
        title = stringResource(R.string.select_profile),
        modifier = modifier,
        onBack = onDone,
        wide = isWideWindow(),
    ) {
        if (groups.size > 1) {
            item(key = "tabs") {
                ChipTabRow(
                    tabs = groups.map { it.displayName() },
                    selectedTabIndex = groupIndex,
                    onTabSelected = { index ->
                        groupIndex = index
                        groups.getOrNull(index)?.let { GroupRepo.setCurrent(it.id) }
                    },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
        if (profiles.isEmpty()) {
            item(key = "empty") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    EmptyState(
                        icon = KitIcons.Server,
                        title = stringResource(R.string.profiles_empty),
                        subtitle = stringResource(R.string.profiles_empty_hint),
                    )
                }
            }
        } else {
            item(key = "nodes") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        profiles.forEach { profile ->
                            item(key = "p-${profile.id}") {
                                RadioButtonPreference(
                                    title = profile.displayName(),
                                    selected = profile.id == selectedId,
                                    onClick = {
                                        if (profile.id != selectedId) ServiceBridge.switchProfile(profile.id)
                                        onDone()
                                    },
                                    summary = selectSummary(context, profile),
                                    startAction = { TagView(text = profile.displayType()) },
                                    titleSuffix = {
                                        if (profile.id == runningId) {
                                            Icon(
                                                modifier = Modifier.size(18.dp),
                                                imageVector = KitIcons.Running,
                                                contentDescription = null,
                                                tint = colors.accent,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The row's second line: address · latency (the profiles tab's condensed result line). */
private fun selectSummary(context: android.content.Context, profile: ProxyEntity): String {
    val parts = ArrayList<String>()
    val address = profile.displayAddress()
    if (address.isNotEmpty()) parts += address
    val latency = profile.latency
    when {
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> parts += context.getString(R.string.test_connect_ok)
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> parts += context.getString(R.string.test_unknown)
        latency < 0 -> parts += profile.testError?.takeIf { it.isNotEmpty() }
            ?.let(moe.matsuri.nb4a.Protocols::genFriendlyMsg)
            ?: context.getString(R.string.unavailable)
        latency > 0 -> parts += "$latency ms"
    }
    return parts.joinToString(" · ")
}
