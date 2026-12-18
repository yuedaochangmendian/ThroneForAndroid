package io.nekohasekai.sagernet.coui.page

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.coui.state.rememberDataVersion
import io.nekohasekai.sagernet.coui.state.rememberSelectionVersion
import io.nekohasekai.sagernet.coui.state.rememberServiceState
import io.nekohasekai.sagernet.coui.ui.CouiCircleAction
import io.nekohasekai.sagernet.coui.ui.CouiConfirmDialog
import io.nekohasekai.sagernet.coui.ui.CouiPage
import io.nekohasekai.sagernet.coui.ui.isWideWindow
import io.nekohasekai.sagernet.coui.ui.ServiceCheckResultsDialog
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.GroupSort
import io.nekohasekai.sagernet.database.GroupSortAction
import io.nekohasekai.sagernet.database.GroupSortMethod
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.nameList
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.ui.test.RankedResult
import io.nekohasekai.sagernet.ui.test.TestFailure
import io.nekohasekai.sagernet.ui.test.TestFormat
import io.nekohasekai.sagernet.ui.test.TestSessionClient
import io.nekohasekai.sagernet.ui.test.TestUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class RemovePrompt(
    val ids: List<Long>,
    val names: List<String>,
    val warning: String,
    val skipConfirmation: Boolean,
)

/**
 * The bulk-test panel as a COUI page (the legacy bottom-sheet TestPanelController): progress, ok/failed/pending
 * counts, URL latency histogram, exit-IP countries, fastest ranking and the actions (connect/select fastest, sort
 * by latency, remove unavailable, stop running test). Reads [TestSessionClient] and sends the same
 * [TestSessionClient] / DataStore commands; the session outlives the page.
 */
@Composable
fun TestPanelPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenServiceChecks: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val colors = COUITheme.colorScheme
    val state by TestSessionClient.state.collectAsStateWithLifecycle()
    val dataVersion = rememberDataVersion()
    val selectionVersion = rememberSelectionVersion()
    val serviceState = rememberServiceState()
    val selectedId = remember(dataVersion, selectionVersion) { DataStore.selectedProxy }
    var runningId by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var removePrompt by remember { mutableStateOf<RemovePrompt?>(null) }
    var serviceResult by remember { mutableStateOf<Pair<String, String>?>(null) }
    var serviceResultsOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(dataVersion, selectionVersion, serviceState) {
        runningId = withContext(Dispatchers.IO) {
            runCatching { ProfileManager.runningProfileId() }.getOrDefault(0L)
        }
    }

    LaunchedEffect(state.running, state.session, state.done) {
        now = System.currentTimeMillis()
        while (state.running) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }

    LaunchedEffect(state.session, state.kind, state.finished, state.testCurrent) {
        val wanted = state.finished && state.testCurrent && state.kind == TestSpec.KIND_SERVICE
        if (!wanted) {
            serviceResult = null
            serviceResultsOpen = false
            return@LaunchedEffect
        }
        val loaded = try {
            withContext(Dispatchers.IO) {
                val targetId = state.rows.keys.firstOrNull { it > 0L } ?: ProfileManager.runningProfileId()
                val profile = if (targetId > 0L) ProfileManager.getProfile(targetId) else null
                val document = profile?.serviceChecks.orEmpty()
                if (document.isEmpty()) null else profile?.displayName().orEmpty() to document
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            null
        }
        serviceResult = loaded
        if (loaded == null) serviceResultsOpen = false
    }

    fun displayName(result: RankedResult): String =
        TestFormat.profileName(context, result.profileId, result.name)

    fun select(profileId: Long, name: String) {
        scope.launch {
            withContext(Dispatchers.IO) {
                val old = DataStore.selectedProxy
                if (old == profileId) return@withContext
                DataStore.selectedProxy = profileId
                ProfileManager.postUpdate(old, noTraffic = true)
                ProfileManager.postUpdate(profileId, noTraffic = true)
                if (DataStore.serviceState.canStop) SagerNet.reloadService()
            }
            snackbar.showSnackbar(context.getString(R.string.test_panel_selected, name))
        }
    }

    fun deleteProfiles(ids: List<Long>) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val running = runCatching { ProfileManager.runningProfileId() }.getOrDefault(0L)
                val outcome = runCatching { ProfileManager.batchDeleteProfiles(ids, stopRunning = false) }.getOrNull()
                running to outcome
            }
            val outcome = result.second ?: return@launch
            TestSessionClient.markRemoved(outcome.deleted)
            val keptRunning = result.first > 0 && result.first in outcome.kept
            val text = context.getString(
                if (keptRunning) R.string.test_panel_removed_kept else R.string.test_panel_removed,
                outcome.deleted.size,
            )
            snackbar.showSnackbar(text)
        }
    }

    fun removableIds(state: TestUiState): List<Long> =
        if (state.kind == TestSpec.KIND_URL) state.failedIds().filter { it != runningId } else emptyList()

    fun askRemoveUnavailable(state: TestUiState) {
        val candidates = removableIds(state)
        if (candidates.isEmpty()) return
        scope.launch {
            val prompt = withContext(Dispatchers.IO) {
                val existingSet = candidates.chunked(ProfileManager.CHUNK)
                    .flatMapTo(HashSet()) { SagerDatabase.proxyDao.existingIds(it) }
                val existing = candidates.filter { it in existingSet }
                val gone = candidates.filter { it !in existingSet }
                if (gone.isNotEmpty()) TestSessionClient.markRemoved(gone)
                if (existing.isEmpty()) return@withContext null
                val shown = existing.take(10)
                val rows = ProfileManager.getProfiles(shown).associateBy { it.id }
                val names = shown.mapNotNull { rows[it]?.displayName() }
                val skip = DataStore.skipDeleteConfirmation
                val warning = if (skip) "" else GroupRepo.hopWarning(existing)
                RemovePrompt(existing, names, warning, skip)
            }
            if (prompt == null) return@launch
            if (prompt.skipConfirmation) {
                deleteProfiles(prompt.ids)
            } else {
                removePrompt = prompt
            }
        }
    }

    fun sort(state: TestUiState) {
        val groupId = state.groupId
        if (groupId <= 0) return
        scope.launch {
            val sorted = withContext(Dispatchers.IO) {
                runCatching { GroupSort.sortProfiles(groupId, GroupSortAction(GroupSortMethod.BY_LATENCY)) }
                    .getOrDefault(false)
            }
            snackbar.showSnackbar(
                context.getString(if (sorted) R.string.test_panel_sorted else R.string.test_panel_sort_busy)
            )
        }
    }

    val active = state.active
    val title = if (active) {
        val step = TestFormat.kindLabel(context, state.kind)
        val kind = if (state.compound && state.kind != TestSpec.KIND_COMPOUND) {
            context.getString(R.string.compound_test_step, step)
        } else {
            step
        }
        if (state.scopeLabel.isEmpty()) kind else context.getString(R.string.test_panel_title, kind, state.scopeLabel)
    } else {
        stringResource(R.string.profiles_test)
    }

    CouiPage(
        title = stringResource(R.string.profiles_test),
        subtitle = if (active) title else "",
        modifier = modifier,
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbar,
        actions = {
            if (state.running) {
                CouiCircleAction(
                    icon = COUIIcons.Close,
                    contentDescription = stringResource(R.string.test_panel_stop),
                    enabled = !state.stopping,
                    container = true,
                    onClick = { TestSessionClient.stop() },
                )
            }
        },
        overlays = {
            val prompt = removePrompt
            if (prompt != null) {
                CouiConfirmDialog(
                    show = true,
                    title = pluralStringResource(
                        R.plurals.confirm_remove_unavailable, prompt.ids.size, prompt.ids.size,
                    ),
                    summary = context.nameList(prompt.names, total = prompt.ids.size) + prompt.warning,
                    confirmText = stringResource(R.string.delete),
                    cancelText = stringResource(android.R.string.cancel),
                    destructive = true,
                    onConfirm = {
                        removePrompt = null
                        deleteProfiles(prompt.ids)
                    },
                    onDismiss = { removePrompt = null },
                )
            }
            val result = serviceResult
            if (serviceResultsOpen && result != null) {
                ServiceCheckResultsDialog(
                    profileName = result.first,
                    document = result.second,
                    onDismiss = { serviceResultsOpen = false },
                    onOpenServices = {
                        serviceResultsOpen = false
                        onOpenServiceChecks()
                    },
                )
            }
        },
    ) {
        if (!active) {
            item(key = "empty") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "empty-row") {
                            BasicComponent(
                                title = stringResource(R.string.profiles_test),
                                summary = stringResource(R.string.test_panel_failure_empty),
                            )
                        }
                    }
                }
            }
            return@CouiPage
        }
        item(key = "status") {
            Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item(key = "header") {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                text = title,
                                style = COUITheme.textStyles.headlineXS,
                                color = colors.labelPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            val statusColor = when {
                                state.failure != TestFailure.NONE -> colors.red
                                state.running -> colors.labelSecondary
                                !state.cancelled && state.ok > 0 -> colors.green
                                else -> colors.labelPrimary
                            }
                            Text(
                                text = statusText(context, state, now),
                                style = COUITheme.textStyles.bodyS,
                                color = statusColor,
                            )
                            if (state.running) {
                                Spacer(Modifier.height(10.dp))
                                io.github.suqi8.coui.kmp.basic.LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    progress = if (state.total > 0) {
                                        state.done.toFloat() / state.total
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                    item(key = "counts") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            CountCell(
                                value = state.ok.toString(),
                                label = stringResource(R.string.test_panel_working),
                                color = colors.green,
                                modifier = Modifier.weight(1f),
                            )
                            CountCell(
                                value = state.failed.toString(),
                                label = stringResource(R.string.test_panel_failed),
                                color = colors.red,
                                modifier = Modifier.weight(1f),
                            )
                            CountCell(
                                value = state.pending.toString(),
                                label = stringResource(
                                    if (state.running) R.string.test_panel_pending else R.string.test_panel_skipped,
                                ),
                                color = colors.labelSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    val canAct = state.finished && !state.testCurrent
                    val best = state.ranking.firstOrNull()
                    if (canAct && best != null && best.profileId != selectedId) {
                        item(key = "action-connect") {
                            BasicComponent(
                                title = stringResource(
                                    if (runningId > 0) R.string.test_panel_action_connect_fastest
                                    else R.string.test_panel_action_select_fastest,
                                ),
                                summary = displayName(best),
                                onClick = { select(best.profileId, displayName(best)) },
                            )
                        }
                    }
                    if (canAct && state.groupId > 0 && state.ok > 0 && state.kind == TestSpec.KIND_URL) {
                        item(key = "action-sort") {
                            BasicComponent(
                                title = stringResource(R.string.test_panel_action_sort_latency),
                                onClick = { sort(state) },
                            )
                        }
                    }
                    val removable = removableIds(state).size
                    if (canAct && removable > 0) {
                        item(key = "action-remove") {
                            BasicComponent(
                                title = context.getString(R.string.test_panel_action_remove, removable),
                                onClick = { askRemoveUnavailable(state) },
                            )
                        }
                    }
                    val storedResult = serviceResult
                    if (state.finished && state.testCurrent && state.kind == TestSpec.KIND_SERVICE &&
                        storedResult != null
                    ) {
                        item(key = "action-service-results") {
                            BasicComponent(
                                title = stringResource(R.string.service_check_results),
                                summary = storedResult.first.ifEmpty { null },
                                onClick = { serviceResultsOpen = true },
                            )
                        }
                    }
                    if (state.finished && state.failure == TestFailure.BUSY) {
                        item(key = "action-stop-other") {
                            BasicComponent(
                                title = stringResource(R.string.test_panel_action_stop_other),
                                onClick = {
                                    TestSessionClient.stopBackgroundSession()
                                    TestSessionClient.dismiss()
                                },
                            )
                        }
                    }
                }
            }
        }

        if (state.kind == TestSpec.KIND_URL && !state.testCurrent) {
            item(key = "histogram") {
                val data = state.histogram
                val bands = data.bandCounts()
                val legend = buildList {
                    add(
                        context.getString(
                            R.string.zz_test_panel_legend,
                            context.getString(R.string.test_panel_band_fast),
                            bands[0],
                        ),
                    )
                    add(
                        context.getString(
                            R.string.zz_test_panel_legend,
                            context.getString(R.string.test_panel_band_medium),
                            bands[1],
                        ),
                    )
                    add(
                        context.getString(
                            R.string.zz_test_panel_legend,
                            context.getString(R.string.test_panel_band_slow),
                            bands[2],
                        ),
                    )
                    add(
                        context.getString(
                            R.string.zz_test_panel_legend,
                            context.getString(R.string.test_panel_failed),
                            data.failed,
                        ),
                    )
                    if (data.connectOnly > 0) {
                        add(
                            context.getString(
                                R.string.zz_test_panel_legend,
                                context.getString(R.string.test_panel_band_connect_only),
                                data.connectOnly,
                            ),
                        )
                    }
                }.joinToString("   ")
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "histogram-title") {
                            Text(
                                text = stringResource(R.string.test_panel_latency),
                                style = COUITheme.textStyles.bodyM,
                                color = colors.labelPrimary,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                            )
                        }
                        item(key = "histogram-chart") {
                            val max = (data.bins.maxOrNull() ?: 0).coerceAtLeast(1)
                            Canvas(
                                Modifier
                                    .fillMaxWidth()
                                    .height(96.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                val gap = 2.dp.toPx()
                                val count = data.bins.size
                                val barWidth = (size.width - gap * (count - 1)) / count
                                val corner = minOf(2.dp.toPx(), barWidth / 2f)
                                data.bins.forEachIndexed { index, value ->
                                    val height = if (value == 0) 2.dp.toPx()
                                    else (size.height * value / max).coerceAtLeast(2.dp.toPx())
                                    val color = when {
                                        index < 5 -> colors.green
                                        index < 10 -> colors.orange
                                        else -> colors.red
                                    }
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(index * (barWidth + gap), size.height - height),
                                        size = Size(barWidth, height),
                                        cornerRadius = CornerRadius(corner, corner),
                                    )
                                }
                            }
                        }
                        item(key = "histogram-legend") {
                            Text(
                                text = legend,
                                style = COUITheme.textStyles.caption,
                                color = colors.labelSecondary,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
            }
        }

        if (state.kind == TestSpec.KIND_IP && state.countries.isNotEmpty()) {
            item(key = "countries") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "countries-title") {
                            Text(
                                text = stringResource(R.string.test_panel_countries),
                                style = COUITheme.textStyles.bodyM,
                                color = colors.labelPrimary,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                            )
                        }
                        state.countries.take(16).forEach { country ->
                            item(key = "country-${country.code}") {
                                val code = if (TestFormat.isCountryCode(country.code)) {
                                    country.code.uppercase()
                                } else {
                                    country.code
                                }
                                val flag = TestFormat.flag(country.code)
                                BasicComponent(
                                    title = listOf(flag, code).filter { it.isNotEmpty() }.joinToString(" "),
                                    summary = country.count.toString(),
                                )
                            }
                        }
                        if (state.countries.size > 16) {
                            item(key = "countries-more") {
                                BasicComponent(title = stringResource(R.string.test_panel_more, state.countries.size - 16))
                            }
                        }
                        if (state.distinctIps > 0) {
                            item(key = "distinct-ips") {
                                BasicComponent(title = stringResource(R.string.test_panel_distinct_ips, state.distinctIps))
                            }
                        }
                    }
                }
            }
        }

        if (state.kind != TestSpec.KIND_IP && !state.testCurrent && state.ranking.isNotEmpty()) {
            item(key = "ranking") {
                Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        item(key = "ranking-title") {
                            Text(
                                text = stringResource(
                                    if (state.running) R.string.test_panel_fastest_so_far else R.string.test_panel_fastest,
                                ),
                                style = COUITheme.textStyles.bodyM,
                                color = colors.labelPrimary,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                            )
                        }
                        state.ranking.take(5).forEachIndexed { index, result ->
                            item(key = "rank-${result.profileId}") {
                                val name = displayName(result)
                                val flag = TestFormat.flag(result.country)
                                val latency = TestFormat.latency(context, result.latency)
                                val value = if (flag.isEmpty()) latency else "$flag $latency"
                                BasicComponent(
                                    title = context.getString(R.string.zz_test_panel_rank, index + 1, name),
                                    summary = value,
                                    onClick = { select(result.profileId, name) },
                                )
                            }
                        }
                        val extra = state.rankable - state.ranking.take(5).size
                        if (extra > 0) {
                            item(key = "ranking-more") {
                                BasicComponent(title = stringResource(R.string.test_panel_more, extra))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CountCell(
    value: String,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val colors = COUITheme.colorScheme
    Column(modifier = modifier, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Text(text = value, style = COUITheme.textStyles.headlineXS, color = color)
        Text(text = label, style = COUITheme.textStyles.caption, color = colors.labelSecondary)
    }
}

private fun statusText(context: android.content.Context, state: TestUiState, now: Long): String {
    if (state.failure != TestFailure.NONE) {
        return context.getString(
            when (state.failure) {
                TestFailure.EMPTY -> R.string.test_panel_failure_empty
                TestFailure.BUSY -> R.string.test_panel_failure_busy
                TestFailure.CORE_DIED -> R.string.test_panel_failure_core_died
                else -> R.string.test_panel_failure_unreachable
            },
        )
    }
    if (state.running && state.total == 0) return context.getString(R.string.test_panel_preparing)
    if (state.running) {
        val elapsed = (now - state.startedAt).coerceAtLeast(0L)
        val text = StringBuilder(context.getString(R.string.test_panel_progress, state.done, state.total))
        text.append(" · ").append(TestFormat.clock(elapsed))
        if (state.stopping) {
            text.append(" · ").append(context.getString(R.string.test_panel_stopping))
        } else if (state.done > 0 && state.pending > 0 && elapsed >= 2000L) {
            val eta = (elapsed.toDouble() / state.done * state.pending).toLong()
            text.append(" · ").append(context.getString(R.string.test_panel_eta, TestFormat.clock(eta)))
        }
        return text.toString()
    }
    return summaryText(context, state)
}

private fun summaryText(context: android.content.Context, state: TestUiState): String {
    if (state.testCurrent) return currentSummary(context, state)
    val elapsed = TestFormat.duration(context, state.finishedAt - state.startedAt)
    val tested = state.ok + state.failed
    val head = if (state.cancelled) {
        context.getString(R.string.test_panel_summary_stopped, tested, state.total, elapsed)
    } else {
        context.getString(R.string.test_panel_summary_tested, tested, elapsed)
    }
    val tail = when {
        state.kind == TestSpec.KIND_IP -> if (state.ok > 0) {
            context.getString(R.string.test_panel_summary_resolved, state.ok, state.countries.size)
        } else {
            context.getString(R.string.test_panel_summary_none_resolved)
        }

        state.kind == TestSpec.KIND_SERVICE -> context.getString(
            if (state.ok > 0) R.string.service_check_summary_results else R.string.service_check_summary_none,
        )

        state.ok == 0 -> context.getString(R.string.test_panel_summary_none_working)
        else -> state.ranking.firstOrNull()?.let {
            context.getString(R.string.test_panel_summary_working_fastest, state.ok, TestFormat.latency(context, it.latency))
        } ?: context.getString(R.string.test_panel_summary_working, state.ok)
    }
    return context.getString(R.string.test_panel_summary, head, tail)
}

private fun currentSummary(context: android.content.Context, state: TestUiState): String {
    val row = state.rows.values.firstOrNull {
        it.ok || it.failed || state.kind == TestSpec.KIND_URL && it.latency == ProxyEntity.LATENCY_INCONCLUSIVE
    } ?: return context.getString(R.string.test_panel_stage_cancelled)
    if (row.failed) return context.getString(R.string.test_panel_current_unavailable, row.error)
    return when {
        state.kind == TestSpec.KIND_IP -> listOf(TestFormat.flag(row.country), row.ip)
            .filter { it.isNotEmpty() }
            .joinToString(" ")

        state.kind == TestSpec.KIND_SERVICE -> context.getString(R.string.service_check_summary_results)
        row.latency > 0 -> TestFormat.latency(context, row.latency)
        row.latency == ProxyEntity.LATENCY_INCONCLUSIVE -> context.getString(R.string.test_unknown)
        else -> context.getString(R.string.test_panel_band_connect_only)
    }
}
