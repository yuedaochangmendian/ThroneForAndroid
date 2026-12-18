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

    private fun transactions(shell: FakeShell, state: File = File(temp.root, "root-proxy-state.properties")) =
        RootProxyTransactions(
            stateFile = state,
            lockFile = File(temp.root, "root-proxy-state.lock"),
            exec = shell::exec,
        )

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

        val state = File(temp.root, "root-proxy-state.properties")
        val loaded = java.util.Properties().apply { state.inputStream().use(::load) }
        assertEquals("true", loaded.getProperty("applied"))
        assertEquals("127.0.0.1:2081", loaded.getProperty("value"))
        assertEquals("proxy.lan:8080", loaded.getProperty("previous"))

        val restored = txn.restore()
        assertEquals(true, restored.getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(state.exists())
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
        assertFalse(File(temp.root, "root-proxy-state.properties").exists())
    }

    @Test
    fun putTimeoutWithUnchangedValueRollsBackWriteAheadState() {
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
        assertFalse(File(temp.root, "root-proxy-state.properties").exists())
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
        val state = File(temp.root, "root-proxy-state.properties")
        assertTrue(state.exists())

        // Later, when root answers again, the retained write-ahead state still recognises our value.
        verifyFails = false
        shell.intercept = null
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(state.exists())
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
        val state = File(temp.root, "root-proxy-state.properties")
        assertTrue(state.exists())

        shell.intercept = null
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(state.exists())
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
        assertFalse(File(temp.root, "root-proxy-state.properties").exists())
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
        assertFalse(File(temp.root, "root-proxy-state.properties").exists())

        // Re-enabling after the external clear records the empty value as the new previous.
        assertTrue(txn.enable("127.0.0.1", 2082).isSuccess)
        val state = File(temp.root, "root-proxy-state.properties")
        val loaded = java.util.Properties().apply { state.inputStream().use(::load) }
        assertEquals("", loaded.getProperty("previous"))
        assertEquals(true, txn.restore().getOrNull())
        assertEquals("", RootProxyState.normalize(shell.setting))
        assertFalse(state.exists())
    }

    @Test
    fun startupRecoveryRestoresStaleProxy() {
        val shell = FakeShell("proxy.lan:8080")
        val first = transactions(shell)
        assertTrue(first.enable("127.0.0.1", 2081).isSuccess)
        // Simulate a killed process: a fresh instance finds the state file and the system value.
        val next = transactions(shell)
        val token = next.beginStartupRecovery()
        next.recoverStartup(token)
        assertEquals("proxy.lan:8080", shell.setting)
        assertFalse(File(temp.root, "root-proxy-state.properties").exists())
    }

    @Test
    fun pendingStartupRecoveryIsSupersededByExplicitEnable() {
        val shell = FakeShell("proxy.lan:8080")
        val first = transactions(shell)
        assertTrue(first.enable("127.0.0.1", 2081).isSuccess)

        val next = transactions(shell)
        val token = next.beginStartupRecovery()
        // The service connected before the startup recovery ran: its enable supersedes it.
        assertTrue(next.enable("127.0.0.1", 2082).isSuccess)
        val commandsAfterEnable = shell.commands.toList()
        next.recoverStartup(token)

        assertEquals("127.0.0.1:2082", shell.setting)
        assertEquals(commandsAfterEnable, shell.commands)
        val state = File(temp.root, "root-proxy-state.properties")
        val loaded = java.util.Properties().apply { state.inputStream().use(::load) }
        assertEquals("127.0.0.1:2082", loaded.getProperty("value"))
        assertEquals("proxy.lan:8080", loaded.getProperty("previous"))
    }

    @Test
    fun operationsFromTwoInstancesShareTheStateLock() {
        val shell = FakeShell("proxy.lan:8080")
        shell.busyNanos = 20_000_000L
        val first = transactions(shell)
        val second = transactions(shell)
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
        assertNotNull(File(temp.root, "root-proxy-state.properties").takeIf { it.isFile })
    }
}
