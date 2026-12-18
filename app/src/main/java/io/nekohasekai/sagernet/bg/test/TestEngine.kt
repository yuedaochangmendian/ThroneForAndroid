package io.nekohasekai.sagernet.bg.test

import io.nekohasekai.sagernet.aidl.ITestSessionCallback
import io.throneproj.mobile.Mobile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicInteger

/**
 * The :bg test engine behind ICoreService.startTest (the desktop TestRunner): one session at a time under a lock held
 * for the whole sweep; interactive sessions are refused while it is held, [queueUrlTests] waits for it.
 */
object TestEngine {

    /** How long a stopped session may take to wind down before its coroutines are cancelled. */
    private const val STOP_GRACE_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val session = Mutex()
    private val sessionIds = AtomicInteger()

    /**
     * Guards [current] and [exclusiveRun] together with the stop paths: a stop validates the running identity under
     * this lock, so a stale stopExclusive/stop callable cannot call Mobile.stopTests() into a newer session.
     */
    private val stateLock = Any()

    @Volatile
    private var current: TestSession? = null

    /** The exclusive run of [startExclusive] while it is in progress. */
    private class ExclusiveRun(val onStop: () -> Unit)

    private var exclusiveRun: ExclusiveRun? = null

    /** Starts a session and returns its id, or -1 while another session runs. */
    fun start(spec: TestSpec, callback: ITestSessionCallback): Int {
        if (!session.tryLock()) return -1
        val test = TestSession(sessionIds.incrementAndGet(), spec, callback)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                test.run()
            } finally {
                finish(test)
            }
        }
        test.job = job
        synchronized(stateLock) {
            current = test
            exclusiveRun = null
        }
        job.start()
        return test.id
    }

    /**
     * Runs [block] on the engine's scope under the session lock, so no session overlaps it; false while one runs
     * (TestRunner::runChainStepTest's tryLock). [stop] and [stopExclusive] call [onStop] and stop the core's tests.
     */
    fun startExclusive(onStop: () -> Unit, block: suspend () -> Unit): Boolean {
        if (!session.tryLock()) return false
        val run = ExclusiveRun(onStop)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                synchronized(stateLock) {
                    if (exclusiveRun === run) exclusiveRun = null
                }
                session.unlock()
            }
        }
        synchronized(stateLock) {
            current = null
            exclusiveRun = run
        }
        job.start()
        return true
    }

    /** Stops the run of [startExclusive] in progress, if any; a session is left alone. */
    fun stopExclusive() {
        synchronized(stateLock) {
            val run = exclusiveRun ?: return
            run.onStop()
            Mobile.stopTests()
        }
    }

    /** TestRunner::stop: the core aborts what runs, the session starts nothing new and ends with onDone(cancelled). */
    fun stop() {
        synchronized(stateLock) {
            val test = current
            if (test != null) {
                test.stop()
                cancelAfterGrace(test)
            } else {
                exclusiveRun?.onStop()
                Mobile.stopTests()
            }
        }
    }

    /** profile_stop (mainwindow_profile_lifecycle.cpp:419-423): a test of the running box ends with the box. */
    fun onRunningClosed() {
        synchronized(stateLock) {
            val test = current?.takeIf { it.spec.testCurrent } ?: return
            test.stop()
            cancelAfterGrace(test)
        }
    }

    private fun cancelAfterGrace(test: TestSession) {
        scope.launch {
            delay(STOP_GRACE_MS)
            test.job?.cancel()
        }
    }

    /** The running session id, 0 when idle. */
    fun runningSession(): Int = synchronized(stateLock) { current?.id ?: 0 }

    /**
     * Waits for a running session to finish, then URL-tests [ids] and persists the results (desktop queueUrlTests);
     * cancelling the caller stops the tests. False when the run was stopped or failed.
     */
    suspend fun queueUrlTests(ids: List<Long>): Boolean = queue(TestSpec.KIND_URL, ids)

    /**
     * Waits for a running session to finish, then IP-tests [ids] and persists the results (desktop queueIpTests);
     * cancelling the caller stops the tests. False when the run was stopped or failed.
     */
    suspend fun queueIpTests(ids: List<Long>): Boolean = queue(TestSpec.KIND_IP, ids)

    private suspend fun queue(kind: Int, ids: List<Long>): Boolean {
        if (ids.isEmpty()) return true
        session.lock()
        val test = TestSession(sessionIds.incrementAndGet(), TestSpec(kind, ids.toLongArray()), null)
        try {
            coroutineScope {
                val job = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { test.run() }
                test.job = job
                synchronized(stateLock) {
                    current = test
                    exclusiveRun = null
                }
                job.start()
                job.join()
            }
        } finally {
            finish(test)
        }
        return test.completed
    }

    private fun finish(test: TestSession) {
        synchronized(stateLock) {
            if (current === test) current = null
        }
        session.unlock()
    }
}
