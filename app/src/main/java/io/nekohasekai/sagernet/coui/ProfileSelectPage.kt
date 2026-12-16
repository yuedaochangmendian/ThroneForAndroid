package io.nekohasekai.sagernet.coui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import moe.matsuri.nb4a.Protocols

/**
 * The notification's "switch profile" picker: the groups' members as radio rows, tap to switch through the same
 * [ServiceBridge.switchProfile] the profiles tab uses, then close. The View SwitchActivity's Compose replacement.
 */
@Composable
fun ProfileSelectPage(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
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
        item(key = "cat") { PreferenceCategory(title = stringResource(R.string.menu_configuration)) }
        item(key = "nodes") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    profiles.forEach { profile ->
                        item(key = "p-${profile.id}") {
                            RadioButtonPreference(
                                modifier = Modifier.background(COUITheme.colorScheme.cardBackground),
                                title = profile.displayName(),
                                selected = profile.id == selectedId,
                                onClick = {
                                    if (profile.id != selectedId) ServiceBridge.switchProfile(profile.id)
                                    onDone()
                                },
                                summary = selectSummary(context, profile, profile.id == runningId),
                                startAction = { TagView(text = profile.displayType()) },
                            )
                        }
                    }
                }
            }
        }
        item(key = "tail") { Spacer(Modifier.height(24.dp)) }
    }
}

/** The row's second line: address · latency · the running mark (the profiles tab's condensed result line). */
private fun selectSummary(context: Context, profile: ProxyEntity, running: Boolean): String {
    val parts = ArrayList<String>()
    val address = profile.displayAddress()
    if (address.isNotEmpty()) parts += address
    val latency = profile.latency
    when {
        latency == ProxyEntity.LATENCY_CONNECT_ONLY -> parts += context.getString(R.string.test_connect_ok)
        latency == ProxyEntity.LATENCY_INCONCLUSIVE -> parts += context.getString(R.string.test_unknown)
        latency < 0 -> parts += profile.testError?.takeIf { it.isNotEmpty() }
            ?.let(Protocols::genFriendlyMsg)
            ?: context.getString(R.string.unavailable)
        latency > 0 -> parts += "$latency ms"
    }
    if (running) parts += "▶"
    return parts.joinToString(" · ")
}
