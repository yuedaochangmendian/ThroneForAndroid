package io.nekohasekai.sagernet.coui.ui

import android.content.Context
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.bg.test.ChainStepReport
import io.nekohasekai.sagernet.bg.test.ChainStepResult
import io.nekohasekai.sagernet.database.ProxyEntity

/** The colour role of one hop test result (the legacy chain editor's StepRole). */
internal enum class ChainStepRole { SUCCESS, DANGER, MUTED }

/** A hop's result text and its explanation (the desktop's tooltip). */
internal class ChainStepRow(val text: String, val explanation: String, val role: ChainStepRole)

/** The rows of a hop test verdict plus its status line. */
internal class ChainStepVerdict(
    val rows: List<ChainStepRow>,
    val status: String,
    val statusRole: ChainStepRole,
)

/** One status line shown before/after a hop test. */
internal data class ChainStepStatus(val text: String, val role: ChainStepRole)

private fun stepLatencyText(context: Context, result: ChainStepResult): String =
    if (result.latency == ProxyEntity.LATENCY_CONNECT_ONLY) {
        context.getString(R.string.test_connect_ok)
    } else {
        context.getString(R.string.test_panel_ms, result.latency)
    }

private fun aloneNote(context: Context, result: ChainStepResult?): String = when {
    result == null -> ""
    ProxyEntity.isWorking(result.latency) -> context.getString(R.string.chain_step_alone, stepLatencyText(context, result))
    else -> context.getString(R.string.chain_step_alone_unavailable)
}

private fun joinLines(vararg lines: String): String = lines.filter { it.isNotEmpty() }.joinToString("\n")

/**
 * The legacy edit_chain.cpp judgeSteps: one row per hop and the status line. [names] is the hop list
 * the test ran on; invalid hops, through/alone outcomes and the group's landing proxy verdict follow the
 * same string semantics as the View editor's chain test.
 */
internal fun judgeChainSteps(context: Context, report: ChainStepReport, names: List<String>): ChainStepVerdict {
    val through = HashMap<Int, ChainStepResult>()
    val alone = HashMap<Int, ChainStepResult>()
    for (result in report.results) (if (result.alone) alone else through)[result.hop] = result
    val invalid = report.invalidHops.toSet()

    val rows = ArrayList<ChainStepRow>()
    var breakAt = -1
    for (i in names.indices) {
        val throughResult = through[i]
        val aloneResult = alone[i]
        rows += when {
            i in invalid -> {
                if (breakAt < 0) breakAt = i
                ChainStepRow(
                    context.getString(R.string.chain_step_invalid),
                    context.getString(R.string.chain_step_invalid_sum),
                    ChainStepRole.DANGER,
                )
            }

            throughResult != null -> when {
                ProxyEntity.isWorking(throughResult.latency) -> ChainStepRow(
                    stepLatencyText(context, throughResult),
                    context.getString(if (i == 0) R.string.chain_step_works else R.string.chain_step_works_through),
                    ChainStepRole.SUCCESS,
                )

                breakAt >= 0 -> ChainStepRow(
                    context.getString(R.string.chain_step_not_reached),
                    joinLines(
                        context.getString(R.string.chain_step_not_reached_sum),
                        aloneNote(context, aloneResult),
                    ),
                    ChainStepRole.MUTED,
                )

                else -> {
                    breakAt = i
                    if (aloneResult != null && ProxyEntity.isWorking(aloneResult.latency)) {
                        ChainStepRow(
                            context.getString(R.string.chain_step_fails_through),
                            joinLines(
                                context.getString(
                                    R.string.chain_step_fails_through_sum,
                                    stepLatencyText(context, aloneResult),
                                ),
                                throughResult.error,
                            ),
                            ChainStepRole.DANGER,
                        )
                    } else {
                        ChainStepRow(
                            context.getString(R.string.unavailable),
                            joinLines(aloneNote(context, aloneResult), throughResult.error),
                            ChainStepRole.DANGER,
                        )
                    }
                }
            }

            aloneResult != null -> ChainStepRow(
                if (ProxyEntity.isWorking(aloneResult.latency)) {
                    stepLatencyText(context, aloneResult)
                } else {
                    context.getString(R.string.unavailable)
                },
                joinLines(context.getString(R.string.chain_step_alone_only_sum), aloneResult.error),
                ChainStepRole.MUTED,
            )

            else -> ChainStepRow(context.getString(R.string.chain_step_not_tested), "", ChainStepRole.MUTED)
        }
    }

    val landing = names.size
    val throughLanding = through[landing]
    val aloneLanding = alone[landing]
    val (status, role) = when {
        report.error.isNotEmpty() -> report.error to ChainStepRole.DANGER
        report.aborted -> context.getString(R.string.chain_step_stopped) to ChainStepRole.MUTED
        breakAt >= 0 ->
            context.getString(R.string.chain_step_breaks_at, breakAt + 1, names[breakAt]) to ChainStepRole.DANGER

        !report.hasLanding -> context.getString(R.string.chain_step_all_work) to ChainStepRole.SUCCESS
        throughLanding != null && ProxyEntity.isWorking(throughLanding.latency) -> {
            val latency = stepLatencyText(context, throughLanding)
            context.getString(R.string.chain_step_landing_works, latency) to ChainStepRole.SUCCESS
        }

        aloneLanding != null && ProxyEntity.isWorking(aloneLanding.latency) ->
            context.getString(R.string.chain_step_landing_fails_through) to ChainStepRole.DANGER

        else -> context.getString(R.string.chain_step_landing_unavailable) to ChainStepRole.DANGER
    }
    return ChainStepVerdict(rows, status, role)
}
