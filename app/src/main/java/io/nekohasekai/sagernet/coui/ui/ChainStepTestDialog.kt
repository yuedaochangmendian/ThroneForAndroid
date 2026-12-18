package io.nekohasekai.sagernet.coui.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.nekohasekai.sagernet.coui.state.ChainStepClient
import io.nekohasekai.sagernet.coui.state.ChainStepOutcome
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.R
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The COUI chain hop test dialog: tests the chain editor's current (unsaved) hop ids through
 * `ICoreService.startChainStepTest`, showing progress, per-hop results and the verdict status.
 * Dismissal or leaving the page cancels the running test and releases the service binding.
 */
@Composable
internal fun ChainStepTestDialog(
    hopIds: List<Long>,
    groupId: Long,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val hops = remember { hopIds.toList() }
    val testingText = stringResource(R.string.chain_step_testing)
    val noHopsText = stringResource(R.string.chain_step_no_hops)
    var testing by remember { mutableStateOf(hops.isNotEmpty()) }
    var status by remember {
        mutableStateOf(
            if (hops.isEmpty()) {
                ChainStepStatus(noHopsText, ChainStepRole.DANGER)
            } else {
                ChainStepStatus(testingText, ChainStepRole.MUTED)
            },
        )
    }
    var rows by remember { mutableStateOf<List<ChainStepRow>>(emptyList()) }
    var rowNames by remember { mutableStateOf<List<String>>(emptyList()) }
    val clientRef = remember { AtomicReference<ChainStepClient?>(null) }
    val disposed = remember { AtomicBoolean(false) }
    val generation = remember { AtomicInteger(0) }

    fun cancelActive() {
        generation.incrementAndGet()
        clientRef.getAndSet(null)?.cancel()
    }

    fun stopTest() {
        if (!testing) return
        testing = false
        cancelActive()
        status = ChainStepStatus(context.getString(R.string.chain_step_stopped), ChainStepRole.MUTED)
        rows = emptyList()
        rowNames = emptyList()
    }

    fun dismiss() {
        disposed.set(true)
        cancelActive()
        onDismiss()
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            cancelActive()
        }
    }

    LaunchedEffect(Unit) {
        if (hops.isEmpty() || !testing) return@LaunchedEffect
        val token = generation.get()
        val names = try {
            withContext(Dispatchers.IO) {
                val profiles = ProfileManager.getProfiles(hops).associateBy { it.id }
                hops.map { id ->
                    profiles[id]?.displayName() ?: context.getString(R.string.grp_missing_profile, id)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logs.w(e)
            hops.map { context.getString(R.string.grp_missing_profile, it) }
        }
        if (disposed.get() || generation.get() != token) return@LaunchedEffect
        rowNames = names
        rows = names.map {
            ChainStepRow(context.getString(R.string.connection_test_testing), "", ChainStepRole.MUTED)
        }
        val callback: (ChainStepOutcome) -> Unit = callback@{ outcome ->
            if (disposed.get() || generation.get() != token) return@callback
            testing = false
            clientRef.set(null)
            when (outcome) {
                is ChainStepOutcome.Done -> {
                    val verdict = judgeChainSteps(context, outcome.report, names)
                    status = ChainStepStatus(verdict.status, verdict.statusRole)
                    rows = verdict.rows
                    rowNames = names
                }

                ChainStepOutcome.Busy -> {
                    status = ChainStepStatus(context.getString(R.string.chain_step_busy), ChainStepRole.DANGER)
                    rows = emptyList()
                    rowNames = emptyList()
                }

                ChainStepOutcome.Unreachable -> {
                    status = ChainStepStatus(
                        context.getString(R.string.test_panel_failure_unreachable),
                        ChainStepRole.DANGER,
                    )
                    rows = emptyList()
                    rowNames = emptyList()
                }
            }
        }
        // Re-check after the suspension: a stop or dismiss may have raced the name lookup.
        if (disposed.get() || generation.get() != token) return@LaunchedEffect
        val client = ChainStepClient(hops.toLongArray(), groupId, callback)
        clientRef.set(client)
        client.start()
    }

    CouiOverlayDialog(
        title = stringResource(R.string.chain_test_hops),
        onDismissRequest = { dismiss() },
        customContent = {
            Column(
                Modifier
                    .padding(horizontal = 24.dp)
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                status?.let { current ->
                    Text(
                        text = current.text,
                        style = COUITheme.textStyles.bodyS,
                        color = chainStepRoleColor(current.role),
                        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                    )
                }
                rows.forEachIndexed { index, row ->
                    Column(Modifier.padding(top = 6.dp)) {
                        Text(
                            text = rowNames.getOrNull(index).orEmpty(),
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.labelPrimary,
                        )
                        Text(
                            text = row.text,
                            style = COUITheme.textStyles.bodyS,
                            color = chainStepRoleColor(row.role),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        if (row.explanation.isNotEmpty()) {
                            Text(
                                text = row.explanation,
                                style = COUITheme.textStyles.caption,
                                color = COUITheme.colorScheme.labelSecondary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        },
    ) {
        if (testing) {
            DialogButtonBar(
                negative = DialogButtonBarAction(
                    text = stringResource(android.R.string.cancel),
                    onClick = { dismiss() },
                ),
                positive = null,
                neutral = DialogButtonBarAction(
                    text = stringResource(R.string.test_panel_stop),
                    onClick = { stopTest() },
                ),
            )
        } else {
            DialogButtonBar(
                negative = null,
                positive = DialogButtonBarAction(
                    text = stringResource(android.R.string.ok),
                    recommended = true,
                    onClick = { dismiss() },
                ),
            )
        }
    }
}

@Composable
private fun chainStepRoleColor(role: ChainStepRole): Color {
    val colors = COUITheme.colorScheme
    return when (role) {
        ChainStepRole.SUCCESS -> colors.success
        ChainStepRole.DANGER -> colors.error
        ChainStepRole.MUTED -> colors.labelSecondary
    }
}
