package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.InstallLoadState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.cardListPositionOf
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.preference.LoadInstallProgressPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.database.RouteRepo
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.route.RuleSetCatalog
import io.nekohasekai.sagernet.route.RuleSets
import io.nekohasekai.sagernet.ui.route.RuleSetLabels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How a picked entry is known: from the catalog, a rule-set URL, or a name the catalog does not list. */
private enum class RuleSetKind { KNOWN, URL, UNKNOWN }

/** One row of the picker: the stored entry, where it comes from, and how it is known. */
private class RuleSetRow(val entry: String, val source: String, val kind: RuleSetKind)

/**
 * The `rule_set` editor: a multi-select over the bundled/refreshed rule-set catalog
 * ([RouteManager.catalog]) with a search field, plus the rule's own entries (URLs and unknown names) on top so they
 * stay selected and are flagged, as [io.nekohasekai.sagernet.ui.route.RuleSetPickerActivity] did. A "custom" row opens
 * the multi-line editor for pasting names or .srs/.json URLs. The result is written by the caller through its
 * newline-list normalizer.
 */
@Composable
internal fun RuleSetPickerDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selected by remember {
        mutableStateOf(initial.map { it.trim() }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet()))
    }
    var query by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf<RuleSetCatalog?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf(false) }

    // Parsing srslist.h is a few megabytes of text: never on the UI thread.
    LaunchedEffect(Unit) {
        try {
            catalog = withContext(Dispatchers.IO) { RouteManager.catalog() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            error = e.message ?: e.toString()
        }
    }

    fun refreshCatalog() {
        if (refreshing) return
        // Set on the main thread before launching so a second tap cannot start a parallel refresh.
        refreshing = true
        error = null
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    val refreshError = RouteRepo.refresh()
                    refreshError to RouteManager.catalog()
                }
                catalog = outcome.second
                error = outcome.first
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.w(e)
                error = e.message ?: e.toString()
            } finally {
                refreshing = false
            }
        }
    }

    if (custom) {
        CouiTextInputDialog(
            title = stringResource(R.string.rule_set_picker_title),
            initial = selected.joinToString("\n"),
            summary = stringResource(R.string.one_per_line),
            multiline = true,
            onDismiss = { custom = false },
            onSave = { text ->
                selected = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet())
                custom = false
            },
        )
        return
    }

    val cancel = stringResource(android.R.string.cancel)
    val ok = stringResource(android.R.string.ok)
    val emptyText = stringResource(R.string.rule_set_catalog_empty)
    // Reused label: the app has no generic "Custom" string of its own and the picker cannot add one (strings.xml is
    // shared with in-flight work); this one reads "Custom" / "自定义" in both locales.
    val customLabel = stringResource(R.string.mux_state_custom) + "…"
    val rows = remember(catalog, query, selected) { pickerRows(catalog, query, selected) }
    CouiOverlayDialog(
        title = stringResource(R.string.rule_set_picker_title),
        summary = stringResource(R.string.picker_selected, selected.size),
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp)) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.rule_set_search),
                    singleLine = true,
                )
                val current = catalog
                val refreshError = error
                if (refreshError != null && current != null && current.size > 0) {
                    PickerError(stringResource(R.string.route_repo_failed, refreshError))
                }
                if (current == null) {
                    if (refreshError != null) {
                        PickerError(stringResource(R.string.route_repo_failed, refreshError))
                    } else {
                        PickerMessage(stringResource(R.string.coui_loading))
                    }
                } else if (current.size == 0) {
                    // Nothing to pick from: offer the same repository download the View picker pointed at.
                    PickerMessage(emptyText)
                    // The repository download as the official progress row: Updating while it runs,
                    // Retry after a failure (the error text stays in the summary).
                    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        CardListGroup {
                            item(key = "update") {
                                LoadInstallProgressPreference(
                                    title = stringResource(R.string.route_update_rule_sets),
                                    summary = refreshError?.let { stringResource(R.string.route_repo_failed, it) },
                                    progressText = stringResource(
                                        when {
                                            refreshing -> R.string.coui_update_running
                                            refreshError != null -> R.string.coui_update_retry
                                            else -> R.string.coui_update_now
                                        },
                                    ),
                                    state = when {
                                        refreshing -> InstallLoadState.Loading
                                        refreshError != null -> InstallLoadState.Failed
                                        else -> InstallLoadState.Idle
                                    },
                                    enabled = !refreshing,
                                    onProgressClick = { refreshCatalog() },
                                )
                            }
                        }
                    }
                } else {
                    val total = rows.size + 1
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        flingBehavior = rememberCOUIFlingBehavior(),
                    ) {
                        itemsIndexed(rows, key = { _, row -> "${row.kind}:${row.entry}" }) { index, row ->
                            CheckboxPreference(
                                title = if (row.kind == RuleSetKind.URL) RuleSetLabels.shortName(row.entry) else row.entry,
                                summary = when (row.kind) {
                                    RuleSetKind.KNOWN -> row.source
                                    RuleSetKind.URL -> stringResource(R.string.rule_set_url_source, row.source)
                                    RuleSetKind.UNKNOWN -> stringResource(R.string.rule_set_unknown)
                                },
                                checked = row.entry in selected,
                                onCheckedChange = { checked ->
                                    val next = LinkedHashSet(selected)
                                    if (checked) next.add(row.entry) else next.remove(row.entry)
                                    selected = next
                                },
                                cardListPosition = cardListPositionOf(index, total),
                            )
                        }
                        item(key = "custom") {
                            BasicComponent(
                                title = customLabel,
                                summary = stringResource(R.string.one_per_line),
                                onClick = { custom = true },
                                cardListPosition = cardListPositionOf(rows.size, total),
                            )
                        }
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = cancel, onClick = onDismiss),
            positive = DialogButtonBarAction(
                text = ok, recommended = true,
                onClick = { onSave(selected.toList()); onDismiss() },
            ),
        )
    }
}

@Composable
private fun PickerMessage(text: String) {
    Text(
        text = text,
        style = COUITheme.textStyles.bodyS,
        color = COUITheme.colorScheme.labelSecondary,
        modifier = Modifier.padding(vertical = 12.dp),
    )
}

@Composable
private fun PickerError(text: String) {
    Text(
        text = text,
        style = COUITheme.textStyles.bodyS,
        color = COUITheme.colorScheme.error,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/**
 * The picker's rows: the selection's entries the catalog cannot speak for first (unknown names above URLs), then the
 * catalog matches with the selected ones on top, exactly as the View picker rebuilt its list.
 */
private fun pickerRows(
    catalog: RuleSetCatalog?,
    query: String,
    selected: Set<String>,
): List<RuleSetRow> {
    if (catalog == null) return emptyList()
    val q = query.trim()
    val extra = selected.filter { catalog.urlOf(it) == null }.map { entry ->
        if (RuleSets.isUrl(entry)) RuleSetRow(entry, RuleSetLabels.source(entry), RuleSetKind.URL)
        else RuleSetRow(entry, "", RuleSetKind.UNKNOWN)
    }.sortedBy { if (it.kind == RuleSetKind.UNKNOWN) 0 else 1 }
        .filter { q.isEmpty() || it.entry.contains(q, ignoreCase = true) }
    val matches = catalog.search(q, Int.MAX_VALUE).map { (name, url) ->
        RuleSetRow(name, RuleSetLabels.source(url), RuleSetKind.KNOWN)
    }
    val (picked, rest) = matches.partition { it.entry in selected }
    return extra + picked + rest
}
