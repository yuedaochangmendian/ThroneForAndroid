package io.nekohasekai.sagernet.coui.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.test.ServiceCatalog
import io.nekohasekai.sagernet.coui.state.ServiceCatalogCache
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.ui.test.ServiceCheckSelector
import io.nekohasekai.sagernet.ui.test.ServiceIcons
import io.nekohasekai.sagernet.ui.test.ServiceResults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val RISK_FLAGS = listOf("vpn", "proxy", "tor", "abuser", "anonymous")

/**
 * The services a service check runs: one section per category, each check a checkbox. Writes
 * `service_check_disabled` and closes; the same setting row's legacy dialog replaced by a COUI page.
 */
@Composable
fun ServiceChecksPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var reloadKey by remember { mutableIntStateOf(0) }
    var catalog by remember { mutableStateOf<ServiceCatalog?>(null) }
    var storedDisabled by remember { mutableStateOf<List<String>>(emptyList()) }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        catalog = null
        val saved = ServiceCatalogCache.load(force = reloadKey > 0)
        val loaded = saved ?: withContext(Dispatchers.IO) { ServiceCheckSelector.described() }
        if (loaded == null || loaded.checks.isEmpty()) {
            error = context.getString(R.string.service_check_services_unknown)
            loading = false
            return@LaunchedEffect
        }
        val disabled = SettingsRegistry.SERVICE_CHECK_DISABLED.read(DataStore.configurationStore)
        catalog = loaded
        storedDisabled = disabled
        checked = loaded.checks.map { it.id }.filter { it !in disabled }.toSet()
        loading = false
    }

    fun save() {
        val current = catalog ?: return
        val listed = current.checks.mapTo(HashSet()) { it.id }
        val unchecked = current.checks.map { it.id }.distinct().filter { it !in checked }
        val disabled = storedDisabled.filterTo(ArrayList()) { it !in listed || it in unchecked }
        for (id in unchecked) if (id !in disabled) disabled.add(id)
        SettingsRegistry.SERVICE_CHECK_DISABLED.write(DataStore.configurationStore, disabled)
        ServiceResults.invalidateDisabled()
        onBack()
    }

    CouiPage(
        title = stringResource(R.string.service_check_services),
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        actions = {
            if (catalog != null) {
                TextButton(text = stringResource(android.R.string.ok), onClick = { save() })
            }
        },
    ) {
        val failure = error
        if (failure != null) {
            item(key = "error") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "error-row") {
                            BasicComponent(
                                title = stringResource(R.string.coui_update_retry),
                                summary = failure,
                                onClick = { reloadKey++ },
                            )
                        }
                    }
                }
            }
            return@CouiPage
        }
        val current = catalog
        if (loading || current == null) {
            item(key = "loading") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "loading-row") { BasicComponent(title = stringResource(R.string.coui_loading)) }
                    }
                }
            }
            return@CouiPage
        }
        val listed = current.categories.mapTo(HashSet()) { it.id }
        val sections = current.categories.map { it.id to ServiceResults.categoryName(context, it.id, it.name) } +
            ("" to ServiceResults.categoryName(context, "", ""))
        val seen = HashSet<String>()
        sections.forEachIndexed { sectionIndex, (id, title) ->
            val members = current.checks.filter { (if (it.category in listed) it.category else "") == id && seen.add(it.id) }
            if (members.isEmpty()) return@forEachIndexed
            item(key = "cat-$sectionIndex-$id") { PreferenceCategory(title = title) }
            item(key = "card-$sectionIndex-$id") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        members.forEach { check ->
                            item(key = "check-${check.id}") {
                                CheckboxPreference(
                                    title = check.name,
                                    summary = check.id,
                                    checked = check.id in checked,
                                    onCheckedChange = { value ->
                                        checked = if (value) checked + check.id else checked - check.id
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

/** A profile's stored service check: each check with its outcome, the region/note and the saved exit IP lookups. */
@Composable
fun ServiceCheckResultsDialog(
    profileName: String,
    document: String,
    onDismiss: () -> Unit,
    onOpenServices: () -> Unit,
) {
    val result = remember(document) { ServiceResults.parse(document) } ?: return
    val context = LocalContext.current
    val colors = COUITheme.colorScheme
    val density = LocalDensity.current
    val iconPx = with(density) { 20.dp.roundToPx() }
    CouiOverlayDialog(
        title = stringResource(R.string.service_check_results),
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                val checked = checkedText(context, result.checkedAt)
                Text(
                    text = if (profileName.isEmpty()) checked else "$profileName · $checked",
                    style = COUITheme.textStyles.caption,
                    color = colors.labelSecondary,
                )
                if (result.error.isNotEmpty()) {
                    Text(
                        text = result.error,
                        style = COUITheme.textStyles.bodyS,
                        color = colors.red,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else {
                    val disabled = ServiceResults.disabled
                    val checks = result.checks.filter { it.id !in disabled }
                    result.categories.forEach { category ->
                        val members = checks.filter { it.category == category.id }
                        if (members.isEmpty()) return@forEach
                        Text(
                            text = ServiceResults.categoryName(context, category.id, category.name),
                            style = COUITheme.textStyles.bodyM,
                            color = colors.labelPrimary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                        members.forEach { check ->
                            val statusColor = when (check.status) {
                                ServiceResults.STATUS_AVAILABLE -> colors.green
                                ServiceResults.STATUS_PARTIAL -> colors.orange
                                ServiceResults.STATUS_RESTRICTED, ServiceResults.STATUS_BLOCKED -> colors.red
                                else -> colors.labelSecondary
                            }
                            Row(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val bitmap = remember(check.id, check.status, iconPx) {
                                    ServiceIcons.bitmap(
                                        context, check.id, check.name,
                                        ServiceIcons.stateOf(check.status), iconPx,
                                    )
                                }
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = check.name,
                                            style = COUITheme.textStyles.bodyS,
                                            color = colors.labelPrimary,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = ServiceResults.statusText(context, check.status),
                                            style = COUITheme.textStyles.bodyS,
                                            color = statusColor,
                                        )
                                    }
                                    val extra = listOf(check.region, check.note)
                                        .filter { it.isNotEmpty() }
                                        .joinToString(" — ")
                                    if (extra.isNotEmpty()) {
                                        Text(
                                            text = extra,
                                            style = COUITheme.textStyles.caption,
                                            color = colors.labelSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (result.ip.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.service_check_ip),
                            style = COUITheme.textStyles.bodyM,
                            color = colors.labelPrimary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                        val kind = ipKind(context, result.ip)
                        if (kind.isNotEmpty()) {
                            Text(
                                text = kind,
                                style = COUITheme.textStyles.bodyS,
                                color = colors.labelPrimary,
                            )
                        }
                        result.ip.forEach { entry ->
                            Text(
                                text = ipLine(context, entry),
                                style = COUITheme.textStyles.caption,
                                color = colors.labelSecondary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = null,
            neutral = DialogButtonBarAction(
                text = stringResource(R.string.service_check_services),
                onClick = {
                    onDismiss()
                    onOpenServices()
                },
            ),
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok),
                recommended = true,
                onClick = onDismiss,
            ),
        )
    }
}

/** The service catalogue checkboxes for the compound test's "choose services" step. */
@Composable
fun ServiceCatalogPickerDialog(
    catalog: ServiceCatalog,
    selected: List<String>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var checked by remember(catalog, selected) {
        mutableStateOf(catalog.checks.map { it.id }.filter { it in selected }.toSet())
    }
    val listed = catalog.categories.mapTo(HashSet()) { it.id }
    val sections = catalog.categories.map { it.id to ServiceResults.categoryName(context, it.id, it.name) } +
        ("" to ServiceResults.categoryName(context, "", ""))
    val seen = HashSet<String>()
    CouiOverlayDialog(
        title = stringResource(R.string.service_check_services),
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                sections.forEachIndexed { sectionIndex, (id, title) ->
                    val members = catalog.checks
                        .filter { (if (it.category in listed) it.category else "") == id && seen.add(it.id) }
                    if (members.isEmpty()) return@forEachIndexed
                    Text(
                        text = title,
                        style = COUITheme.textStyles.bodyM,
                        color = COUITheme.colorScheme.labelSecondary,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                    members.forEach { check ->
                        CheckboxPreference(
                            title = check.name,
                            summary = check.id,
                            checked = check.id in checked,
                            onCheckedChange = { value ->
                                checked = if (value) checked + check.id else checked - check.id
                            },
                        )
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = stringResource(android.R.string.cancel), onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok),
                recommended = true,
                onClick = {
                    // Services that the definitions no longer list keep their previous selection.
                    val order = catalog.checks.map { it.id }.distinct()
                    val picked = order.filter { it in checked } + selected.filter { it !in order }
                    onConfirm(picked)
                },
            ),
        )
    }
}

private fun checkedText(context: Context, at: Long): String {
    val now = System.currentTimeMillis()
    if (now / 1000 - at < 60) return context.getString(R.string.service_check_checked_now)
    val ago = DateUtils.getRelativeTimeSpanString(
        at * 1000, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE,
    )
    return context.getString(R.string.service_check_checked_at, ago)
}

private fun ipKind(context: Context, entries: List<JsonObject>): String {
    val traits = HashSet<String>()
    for (entry in entries) {
        traits.add(entry.string("type").lowercase())
        for (flag in entry.array("flags").strings()) traits.add(flag.lowercase())
    }
    val kind = when {
        "hosting" in traits || "datacenter" in traits -> context.getString(R.string.service_ip_datacenter)
        "mobile" in traits -> context.getString(R.string.service_ip_mobile)
        "business" in traits -> context.getString(R.string.service_ip_business)
        "isp" in traits -> context.getString(R.string.service_ip_residential)
        else -> ""
    }
    val flagged = RISK_FLAGS.filter { it in traits }
    return listOf(kind, if (flagged.isNotEmpty()) {
        context.getString(R.string.service_ip_listed_as, flagged.joinToString(", "))
    } else {
        ""
    }).filter { it.isNotEmpty() }.joinToString(", ")
}

private fun ipLine(context: Context, entry: JsonObject): String {
    val provider = entry.string("provider")
    val error = entry.string("error")
    if (error.isNotEmpty()) return "$provider: $error"
    fun joined(parts: List<String>, separator: String) = parts.filter { it.isNotEmpty() }.joinToString(separator)
    val risk = if (entry.isNumber("risk")) entry.int("risk") else -1
    val details = joined(
        listOf(
            joined(listOf(entry.string("ip"), entry.string("cc")), " "),
            joined(listOf(entry.string("asn"), entry.string("org")), " "),
            entry.string("type"),
            if (risk >= 0) context.getString(R.string.service_ip_risk, risk) else "",
            joined(entry.array("flags").strings(), ", "),
        ),
        " · ",
    )
    return if (details.isEmpty()) provider else "$provider: $details"
}
