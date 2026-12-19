package io.nekohasekai.sagernet.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RootProxyTransactionsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private class FakeShell(initial: String) {
        var setting: String = initial
        val commands = ArrayList<String>()

        /** Intercepts commands first; return null to fall back to the stateful default. */
        var intercept: ((String) -> RootExecResult?)? = null
        var available = true
        var busyNanos = 0L
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        fun exec(command: String): RootExecResult? {
            val nowActive = active.incrementAndGet()
            maxActive.accumulateAndGet(nowActive) { a, b -> maxOf(a, b) }
            try {
                if (busyNanos > 0) TimeUnit.NANOSECONDS.sleep(busyNanos)
                commands.add(command)
                if (!available) return null
                intercept?.invoke(command)?.let { return it }
                return when {
                    command == "settings get global http_proxy" -> RootExecResult(0, setting)
                    command.startsWith("settings put global http_proxy ") -> {
                        setting = unquote(command.removePrefix("settings put global http_proxy "))
                        RootExecResult(0, "")
                    }
                    else -> RootExecResult(1, "unexpected command: $command")
                }
            } finally {
                active.decrementAndGet()
            }
        }

        private fun unquote(raw: String): String =
            if (raw.startsWith("'") && raw.endsWith("'") && raw.length >= 2) raw.substring(1, raw.length - 1) else raw
    }

    private fun transactions(
        shell: FakeShell,
        state: File = File(temp.root, "root-proxy-state.properties"),
        lock: File = File(temp.root, "root-proxy-state.lock"),
        lease: File = File(temp.root, "root-proxy-connection.lock"),
    ) = RootProxyTransactions(
        stateFile = state,
        lockFile = lock,
        leaseFile = lease,
        exec = shell::exec,
    )

    private fun stateFile(): File = File(temp.root, "root-proxy-state.properties")

    private fun loadState(): java.util.Properties =
        java.util.Properties().apply { stateFile().inputStream().use(::load) }

    @Test
    fun enableAppliesProxyAndRestoreRevertsIt() {
        val shell = FakeShell("proxy.lan:8080")
        val txn = transactions(shell)

        val enabled = txn.enable("127.0.0.1", 2081)
        assertTrue(enabled.isSuccess)
        assertEquals("127.0.0.1:2081", shell.setting)
        assertEquals(
            listOf("settings get global http_proxy", "settings put global http_proxy '127.0.0.1:2081'"),
            shell.commands,
        )

        val loaded = loadState()
        assertEquals("true", loaded.getProperty("applied"))
        assertEquals("127.0.0.1:2081", loaded.getProperty("value"))
        assertEquals("proxy.lan:8080", loaded.getProperty("previous"))

        val restored = txn.restore()
        assertEquals(true, restored.getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun putTimeoutWithLandedValueIsTreatedAsSuccess() {
        val shell = FakeShell("proxy.lan:8080")
        shell.intercept = { command ->
            if (command.startsWith("settings put global http_proxy ")) {
                // The put landed even though the shell timed out before returning.
                shell.setting = "127.0.0.1:2081"
                RootExecResult(-1, "", timedOut = true)
            } else {
                null
            }
        }
        val txn = transactions(shell)

        val result = txn.enable("127.0.0.1", 2081)
        assertTrue(result.isSuccess)
        assertEquals("127.0.0.1:2081", shell.setting)
        assertEquals(2, shell.commands.count { it == "settings get global http_proxy" })

        shell.intercept = null
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun putTimeoutWithUnchangedValueKeepsStateSoALatePutStaysTracked() {
        val shell = FakeShell("proxy.lan:8080")
        shell.intercept = { command ->
            if (command.startsWith("settings put global http_proxy ")) {
                RootExecResult(-1, "", timedOut = true)
            } else {
                null
            }
        }
        val txn = transactions(shell)

        val result = txn.enable("127.0.0.1", 2081)
        assertTrue(result.isFailure)
        assertEquals("proxy.lan:8080", shell.setting)
        // Killing su does not kill the `settings` child, which may still land the put after the
        // verification: the state has to survive that, and a restore then recognises the value.
        assertTrue(stateFile().exists())

        shell.intercept = null
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun latePutAfterATimedOutEnableIsStillRestored() {
        val shell = FakeShell("proxy.lan:8080")
        shell.intercept = { command ->
            if (command.startsWith("settings put global http_proxy ")) {
                RootExecResult(-1, "", timedOut = true)
            } else {
                null
            }
        }
        val txn = transactions(shell)
        assertTrue(txn.enable("127.0.0.1", 2081).isFailure)

        // The orphaned `settings` process lands the put after the verification said it had not.
        shell.intercept = null
        shell.setting = "127.0.0.1:2081"
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun putTimeoutWithUnknownOutcomeKeepsWriteAheadStateForLaterRestore() {
        val shell = FakeShell("proxy.lan:8080")
        var verifyFails = true
        var putAttempted = false
        shell.intercept = { command ->
            when {
                command.startsWith("settings put global http_proxy ") -> {
                    putAttempted = true
                    shell.setting = "127.0.0.1:2081" // assume it landed
                    RootExecResult(-1, "", timedOut = true)
                }
                verifyFails && putAttempted && command == "settings get global http_proxy" ->
                    RootExecResult(-1, "", timedOut = true)
                else -> null
            }
        }
        val txn = transactions(shell)

        val result = txn.enable("127.0.0.1", 2081)
        assertTrue(result.isFailure)
        assertTrue(stateFile().exists())

        // Later, when root answers again, the retained write-ahead state still recognises our value.
        verifyFails = false
        shell.intercept = null
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun restoreFailureKeepsStateForRetry() {
        val shell = FakeShell("proxy.lan:8080")
        val txn = transactions(shell)
        assertTrue(txn.enable("127.0.0.1", 2081).isSuccess)

        shell.intercept = { command ->
            if (command.startsWith("settings put global http_proxy ")) RootExecResult(1, "permission denied") else null
        }
        val failed = txn.restore()
        assertTrue(failed.isFailure)
        assertTrue(failed.exceptionOrNull()!!.message!!.contains("恢复系统 http_proxy 失败"))
        assertTrue(stateFile().exists())

        shell.intercept = null
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun restorePutTimeoutWithLandedValueClearsState() {
        val shell = FakeShell("proxy.lan:8080")
        val txn = transactions(shell)
        assertTrue(txn.enable("127.0.0.1", 2081).isSuccess)

        shell.intercept = { command ->
            if (command.startsWith("settings put global http_proxy ")) {
                shell.setting = "proxy.lan:8080"
                RootExecResult(-1, "", timedOut = true)
            } else {
                null
            }
        }
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun restoreWithoutStateReturnsFalseWithoutRunningShell() {
        val shell = FakeShell("proxy.lan:8080")
        val txn = transactions(shell)
        assertEquals(false, txn.restore().getOrNull())
        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun restoreDoesNotResurrectPreviousAfterExternalClear() {
        val shell = FakeShell("proxy.lan:8080")
        val txn = transactions(shell)
        assertTrue(txn.enable("127.0.0.1", 2081).isSuccess)

        shell.setting = "" // another component cleared the system proxy to :0 / null
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("", shell.setting)
        assertFalse(stateFile().exists())

        // Re-enabling after the external clear records the empty value as the new previous.
        assertTrue(txn.enable("127.0.0.1", 2082).isSuccess)
        assertEquals("", loadState().getProperty("previous"))
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("", RootProxyState.normalize(shell.setting))
        assertFalse(stateFile().exists())
    }

    @Test
    fun startupRecoveryRestoresProxyLeftByADeadConnection() {
        val shell = FakeShell("proxy.lan:8080")
        val first = transactions(shell)
        assertTrue(first.enable("127.0.0.1", 2081).isSuccess)
        // The process that applied it is gone: the kernel released its lease, only the state file is left.
        first.releaseConnectionLease()

        val next = transactions(shell)
        val token = next.beginStartupRecovery()
        next.recoverStartup(token)
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun startupRecoveryKeepsProxyWhileAConnectionHoldsTheLease() {
        val shell = FakeShell("proxy.lan:8080")
        // The :bg service applied the proxy and is still running, so its lease is held.
        val bg = transactions(shell)
        assertTrue(bg.enable("127.0.0.1", 2081).isSuccess)

        // A fresh main process must not restore the active connection's proxy.
        val main = transactions(shell)
        main.recoverStartup(main.beginStartupRecovery())
        assertEquals("127.0.0.1:2081", shell.setting)
        assertTrue(stateFile().exists())

        // Once the connection is gone, recovery restores the previous value.
        bg.releaseConnectionLease()
        val afterCrash = transactions(shell)
        afterCrash.recoverStartup(afterCrash.beginStartupRecovery())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun failedRestoreStillReleasesTheLeaseSoRecoveryCanFinishTheJob() {
        val shell = FakeShell("proxy.lan:8080")
        val bg = transactions(shell)
        assertTrue(bg.enable("127.0.0.1", 2081).isSuccess)

        // The connection stops while root is unavailable: the restore fails and the proxy stays behind.
        shell.available = false
        assertTrue(bg.restore().isFailure)
        assertTrue(stateFile().exists())
        shell.available = true

        // The stale proxy no longer looks like a live connection, so a later startup heals it.
        val main = transactions(shell)
        main.recoverStartup(main.beginStartupRecovery())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun enableRefusesWhileAnotherConnectionHoldsTheLease() {
        val shell = FakeShell("proxy.lan:8080")
        val running = transactions(shell)
        assertTrue(running.enable("127.0.0.1", 2081).isSuccess)

        val second = transactions(shell)
        val result = second.enable("127.0.0.1", 2082)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("另一个连接"))
        // The running connection's setting and state are untouched.
        assertEquals("127.0.0.1:2081", shell.setting)
        assertEquals("127.0.0.1:2081", loadState().getProperty("value"))
    }

    @Test
    fun restoreRefusesWhileAnotherConnectionHoldsTheLease() {
        val shell = FakeShell("proxy.lan:8080")
        val running = transactions(shell)
        assertTrue(running.enable("127.0.0.1", 2081).isSuccess)

        // The manual restore button of the main process must not undo a running connection's proxy.
        val manual = transactions(shell)
        val result = manual.restore()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("运行中的连接"))
        assertEquals("127.0.0.1:2081", shell.setting)
        assertTrue(stateFile().exists())
    }

    @Test
    fun pendingStartupRecoveryIsSupersededByExplicitEnable() {
        val shell = FakeShell("proxy.lan:8080")
        val first = transactions(shell)
        assertTrue(first.enable("127.0.0.1", 2081).isSuccess)
        first.releaseConnectionLease()

        val next = transactions(shell)
        val token = next.beginStartupRecovery()
        // The service connected before the startup recovery ran: its enable supersedes it.
        assertTrue(next.enable("127.0.0.1", 2082).isSuccess)
        val commandsAfterEnable = shell.commands.toList()
        next.recoverStartup(token)

        assertEquals("127.0.0.1:2082", shell.setting)
        assertEquals(commandsAfterEnable, shell.commands)
        val loaded = loadState()
        assertEquals("127.0.0.1:2082", loaded.getProperty("value"))
        assertEquals("proxy.lan:8080", loaded.getProperty("previous"))
    }

    @Test
    fun enableThatChangesNothingLeavesAPendingStartupRecoveryAlone() {
        val shell = FakeShell("proxy.lan:8080")
        val first = transactions(shell)
        assertTrue(first.enable("127.0.0.1", 2081).isSuccess)
        first.releaseConnectionLease()

        // A start that fails before writing anything must not cancel the pending recovery.
        val next = transactions(shell)
        val token = next.beginStartupRecovery()
        shell.available = false
        assertTrue(next.enable("127.0.0.1", 2082).isFailure)
        shell.available = true

        next.recoverStartup(token)
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(stateFile().exists())
    }

    @Test
    fun corruptStateFileFailsRestoreAndIsQuarantined() {
        val shell = FakeShell("proxy.lan:8080")
        val txn = transactions(shell)
        assertTrue(txn.enable("127.0.0.1", 2081).isSuccess)
        stateFile().writeText("applied=true\nvalue=\\uZZZZ")
        val commandsBefore = shell.commands.size

        val failed = txn.restore()
        assertTrue(failed.isFailure)
        assertTrue(failed.exceptionOrNull()!!.message!!.contains("已损坏"))
        // Nothing was run against the system setting, and the unreadable file is out of the way.
        assertEquals(commandsBefore, shell.commands.size)
        assertEquals("127.0.0.1:2081", shell.setting)
        assertFalse(stateFile().exists())
        assertTrue(File(temp.root, "root-proxy-state.properties.corrupt").exists())
    }

    @Test
    fun enableStartsFreshWhenTheStateFileIsCorrupt() {
        val shell = FakeShell("proxy.lan:8080")
        stateFile().writeText("applied=true\nvalue=\\uZZZZ")

        val txn = transactions(shell)
        assertTrue(txn.enable("127.0.0.1", 2081).isSuccess)
        val loaded = loadState()
        assertEquals("127.0.0.1:2081", loaded.getProperty("value"))
        assertEquals("proxy.lan:8080", loaded.getProperty("previous"))
    }

    @Test
    fun truncatedStateFileIsNotMistakenForNoState() {
        val shell = FakeShell("proxy.lan:8080")
        stateFile().writeText("applied=true\n")

        val txn = transactions(shell)
        val failed = txn.restore()
        assertTrue(failed.isFailure)
        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun transactionFailsInsteadOfRunningWithoutTheStateLock() {
        val shell = FakeShell("proxy.lan:8080")
        val missingDir = File(temp.root, "does-not-exist")
        val txn = transactions(shell, lock = File(missingDir, "root-proxy-state.lock"))

        val result = txn.enable("127.0.0.1", 2081)
        assertTrue(result.isFailure)
        assertTrue(shell.commands.isEmpty())
        assertFalse(stateFile().exists())
    }

    @Test
    fun operationsFromTwoInstancesShareTheStateLock() {
        val shell = FakeShell("proxy.lan:8080")
        shell.busyNanos = 20_000_000L
        // Separate leases: the two instances stand in for connections that do not contend for the setting.
        val first = transactions(shell, lease = File(temp.root, "lease-a.lock"))
        val second = transactions(shell, lease = File(temp.root, "lease-b.lock"))
        val start = CountDownLatch(1)
        val done = CountDownLatch(2)
        val failures = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)

        fun run(txn: RootProxyTransactions) {
            Thread {
                try {
                    start.await(5, TimeUnit.SECONDS)
                    txn.enable("127.0.0.1", 2081).getOrThrow()
                } catch (e: Throwable) {
                    failures.compareAndSet(null, e)
                } finally {
                    done.countDown()
                }
            }.start()
        }
        run(first)
        run(second)
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS))
        if (failures.get() != null) throw AssertionError(failures.get())
        assertEquals(1, shell.maxActive.get())
        assertNotNull(stateFile().takeIf { it.isFile })
    }
}
