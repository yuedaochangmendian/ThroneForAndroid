package io.nekohasekai.sagernet.coui

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import io.nekohasekai.sagernet.coui.kit.Card
import io.nekohasekai.sagernet.coui.kit.CardListGroup
import io.nekohasekai.sagernet.coui.kit.CheckboxPreference
import io.nekohasekai.sagernet.coui.kit.KitIcons
import io.nekohasekai.sagernet.coui.kit.KitTextField
import io.nekohasekai.sagernet.coui.kit.PreferenceCategory
import io.nekohasekai.sagernet.coui.kit.SwitchPreference
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.route.RouteRule
import io.nekohasekai.sagernet.utils.PackageCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The routing-rule app picker: a searchable multi-select list of installed apps plus the "unknown apps" entry, the
 * same choice [io.nekohasekai.sagernet.ui.AppListActivity] offers. Returns the package names in selection order;
 * the rule editor stores them under `package_name` through its cache-store binding.
 */
private class AppPickerEntry(
    val packageName: String,
    val label: String,
    val system: Boolean,
    val unknown: Boolean = false,
)

@Composable
fun AppPickerPage(
    selected: List<String>,
    onBack: () -> Unit,
    onDone: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var loaded by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<AppPickerEntry>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(selected.distinct().toCollection(LinkedHashSet())) }

    LaunchedEffect(Unit) {
        val entries = withContext(Dispatchers.IO) {
            PackageCache.awaitLoadSync()
            val snapshot = PackageCache.snapshot()
            val list = snapshot.installedPackages.values
                .filter { it.packageName != BuildConfig.APPLICATION_ID }
                .mapNotNull { info ->
                    info.applicationInfo?.let { app ->
                        AppPickerEntry(
                            packageName = info.packageName,
                            label = app.loadLabel(context.packageManager).toString(),
                            system = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        )
                    }
                }
                .toMutableList()
            list.add(
                0,
                AppPickerEntry(
                    RouteRule.UNKNOWN_PACKAGE,
                    context.getString(R.string.route_rule_unknown_apps),
                    system = false,
                    unknown = true,
                ),
            )
            // A selected package that is not installed stays listed, so it survives a round trip.
            for (name in selected) {
                if (name == RouteRule.UNKNOWN_PACKAGE || list.any { it.packageName == name }) continue
                list.add(AppPickerEntry(name, name, system = false))
            }
            list.sortedWith(compareBy({ !it.unknown }, { it.label.lowercase() }))
        }
        apps = entries
        loaded = true
    }

    val visible = remember(apps, query, showSystem, chosen) {
        apps.filter { entry -> entry.unknown || showSystem || !entry.system || entry.packageName in chosen }
            .filter { entry ->
                entry.unknown || query.isBlank() ||
                    entry.label.contains(query, ignoreCase = true) ||
                    entry.packageName.contains(query, ignoreCase = true)
            }
    }

    CouiPage(
        title = stringResource(R.string.select_apps),
        modifier = modifier,
        subtitle = stringResource(R.string.picker_selected, chosen.size),
        onBack = onBack,
        wide = isWideWindow(),
        actions = {
            CouiCircleAction(
                icon = KitIcons.Ok,
                contentDescription = stringResource(android.R.string.ok),
                container = true,
                onClick = { onDone(chosen.toList()) },
            )
        },
    ) {
        item(key = "search") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                Box(Modifier.padding(12.dp)) {
                    KitTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.search_apps),
                        singleLine = true,
                    )
                }
            }
        }
        item(key = "system") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                CardListGroup {
                    item(key = "show-system") {
                        SwitchPreference(
                            checked = showSystem,
                            onCheckedChange = { showSystem = it },
                            title = stringResource(R.string.show_system_apps),
                        )
                    }
                }
            }
        }
        item(key = "cat-apps") {
            PreferenceCategory(title = stringResource(R.string.apps, visible.size))
        }
        if (!loaded) {
            item(key = "loading") { Text(text = "…", kind = CouiTextKind.ItemSummary, modifier = Modifier.padding(16.dp)) }
        }
        items(visible, key = { it.packageName }) { entry ->
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) {
                CardListGroup {
                    item(key = "app-${entry.packageName}") {
                        CheckboxPreference(
                            title = entry.label,
                            summary = when {
                                entry.unknown -> stringResource(R.string.route_rule_unknown_apps_desc)
                                entry.system -> entry.packageName
                                entry.label == entry.packageName -> null
                                else -> entry.packageName
                            },
                            checked = entry.packageName in chosen,
                            onCheckedChange = { checked ->
                                val next = LinkedHashSet(chosen)
                                if (checked) next.add(entry.packageName) else next.remove(entry.packageName)
                                chosen = next
                            },
                        )
                    }
                }
            }
        }
    }
}
