package io.nekohasekai.sagernet.coui.state

import android.os.Handler
import android.os.Looper
import io.nekohasekai.sagernet.aidl.IChainStepCallback
import io.nekohasekai.sagernet.aidl.ICoreService
import io.nekohasekai.sagernet.bg.CoreServiceClient
import io.nekohasekai.sagernet.bg.test.ChainStepReport
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher

/** The outcome of one chain hop test run ([ChainStepClient]). */
internal sealed interface ChainStepOutcome {
    class Done(val report: ChainStepReport) : ChainStepOutcome
    data object Busy : ChainStepOutcome
    data object Unreachable : ChainStepOutcome
}

/**
 * COUI's one-run client for `ICoreService.startChainStepTest`: binds :bg for the test, reports its outcome
 * to [onOutcome] on the main thread at most once, and releases the binding afterwards. [cancel] stops the
 * test in :bg and drops the outcome. Main thread only.
 */
internal class ChainStepClient(
    private val hops: LongArray,
    private val groupId: Long,
    private val onOutcome: (ChainStepOutcome) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var unbind: (() -> Unit)? = null
    private var service: ICoreService? = null
    private var started = false
    private var cancelled = false
    private var finished = false

    private val timeout = Runnable {
        if (finished) return@Runnable
        when {
            service == null -> finish(ChainStepOutcome.Unreachable)
            !started -> {
                // The binder call is stuck after connect: report unreachable and remember to stop
                // the test if the late answer turns out to have accepted it.
                cancelled = true
                finish(ChainStepOutcome.Unreachable)
            }
        }
    }

    private val callback = object : IChainStepCallback.Stub() {
        override fun onDone(report: ChainStepReport?) {
            main.post { finish(if (report != null) ChainStepOutcome.Done(report) else ChainStepOutcome.Unreachable) }
        }
    }

    fun start() {
        unbind = try {
            CoreServiceClient.bindPersistent(
                onConnected = { service -> main.post { onConnected(service) } },
                onDisconnected = { main.post { finish(ChainStepOutcome.Unreachable) } },
            )
        } catch (e: Exception) {
            Logs.w(e)
            main.post { finish(ChainStepOutcome.Unreachable) }
            return
        }
        main.postDelayed(timeout, CONNECT_TIMEOUT_MS)
    }

    fun cancel() {
        if (finished) return
        finished = true
        cancelled = true
        main.removeCallbacks(timeout)
        val current = service
        when {
            current == null -> release()
            started -> stopAndRelease(current)
            else -> {
                // Release now so a hung start cannot pin the binding; the late start answer still
                // carries the service reference and stops the test if it was accepted.
                release()
            }
        }
    }

    private fun onConnected(service: ICoreService) {
        if (finished || this.service != null) return
        this.service = service
        main.removeCallbacks(timeout)
        runOnDefaultDispatcher {
            val accepted = try {
                service.startChainStepTest(hops, groupId, callback)
            } catch (e: Exception) {
                Logs.w(e)
                null
            }
            onMainDispatcher {
                if (finished || cancelled) {
                    // Cancelled, disconnected or timed out while the start was in flight. Never
                    // leave an accepted exclusive test running in :bg without a way to stop it.
                    if (accepted == true) stopAndRelease(service) else release()
                    return@onMainDispatcher
                }
                when (accepted) {
                    null -> finish(ChainStepOutcome.Unreachable)
                    false -> finish(ChainStepOutcome.Busy)
                    true -> {
                        main.removeCallbacks(timeout)
                        started = true
                    }
                }
            }
        }
    }

    private fun finish(outcome: ChainStepOutcome) {
        if (finished) return
        finished = true
        main.removeCallbacks(timeout)
        release()
        onOutcome(outcome)
    }

    private fun stopAndRelease(service: ICoreService) {
        runOnDefaultDispatcher {
            try {
                service.stopChainStepTest()
            } catch (e: Exception) {
                Logs.w(e)
            }
            onMainDispatcher { release() }
        }
    }

    private fun release() {
        unbind?.invoke()
        unbind = null
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000L
    }
}
