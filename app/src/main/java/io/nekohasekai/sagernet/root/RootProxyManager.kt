package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnIoDispatcher
import java.io.File
import java.io.RandomAccessFile
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Applies Android's global `http_proxy` setting to the mixed inbound through root su or
 * Shizuku rish, remembers the previous value and restores it when the connection stops.
 * State is a tiny properties file (rather than process-cached SharedPreferences) because the
 * service runs in :bg while the Root page's restore button runs in the main process.
 *
 * Both the state file and the global setting are a cross-process transaction: enable/restore
 * hold a [RandomAccessFile] channel lock on `root-proxy-state.lock` in addition to the JVM
 * monitor so the main process and :bg never interleave a read-modify-write. State is written
 * BEFORE `settings put`, so a crash between the two never leaves an untracked system proxy.
 */
object RootProxyManager {

    private val transactions by lazy {
        val dir = app.filesDir
        RootProxyTransactions(
            stateFile = File(dir, "root-proxy-state.properties"),
            lockFile = File(dir, "root-proxy-state.lock"),
            exec = { command -> RootShell.exec(command) },
            info = { message -> Logs.i(message) },
            warn = { message -> Logs.w(message) },
        )
    }

    /** @return success when the global proxy now points at [host]:[port]; failure with a user-readable reason. */
    fun enable(host: String, port: Int): Result<Unit> = transactions.enable(host, port)

    /**
     * Restores the previous value if this app applied the proxy (or clears our state if another
     * component changed it meanwhile). Returns success(true) when something was restored/cleared,
     * success(false) when there was no saved state.
     */
    fun restore(): Result<Boolean> = transactions.restore()

    fun restoreQuietly() = transactions.restoreQuietly()

    /**
     * Called once in the :bg process's Application.onCreate. A fresh :bg process means no
     * connection is running, so a global http_proxy left behind by a crash or force-stop is
     * restored before a new connection can apply its own. Any explicit enable/restore that
     * starts first supersedes this recovery.
     */
    fun scheduleStartupRecovery() {
        val token = transactions.beginStartupRecovery()
        runOnIoDispatcher { transactions.recoverStartup(token) }
    }
}

/**
 * The state-file + `settings` transaction behind [RootProxyManager], with the shell and files
 * injected so the timeout/verification paths can be unit-tested without root or Android.
 */
internal class RootProxyTransactions(
    private val stateFile: File,
    private val lockFile: File,
    private val exec: (String) -> RootExecResult?,
    private val info: (String) -> Unit = {},
    private val warn: (String) -> Unit = {},
) {

    private val monitor = monitorFor(stateFile)
    private val recoveryGeneration = AtomicLong(0)

    init {
        runCatching { stateFile.parentFile?.mkdirs() }
    }

    fun beginStartupRecovery(): Long = recoveryGeneration.get()

    fun recoverStartup(token: Long) {
        withStateLock {
            if (recoveryGeneration.get() != token) {
                info("root proxy startup recovery superseded")
                return@withStateLock
            }
            restoreLocked().exceptionOrNull()?.let {
                warn("root proxy startup recovery: ${it.readableMessage}")
            }
        }
    }

    /** @return success when the global proxy now points at [host]:[port]; failure with a user-readable reason. */
    fun enable(host: String, port: Int): Result<Unit> {
        if (port !in 1..65535) return Result.failure(IllegalArgumentException("mixed 入站端口无效"))
        return withStateLock {
            // Any explicit enable cancels a pending startup recovery.
            recoveryGeneration.incrementAndGet()
            val value = RootProxyState.formatProxyValue(host, port)
            val priorState = loadState()
            val currentResult = exec("settings get global http_proxy")
                ?: return@withStateLock Result.failure(
                    IllegalStateException("需要 root (su) 或 Shizuku rish 才能设置全局代理"),
                )
            if (currentResult.timedOut || currentResult.code != 0) {
                return@withStateLock Result.failure(
                    IllegalStateException("读取系统 http_proxy 失败: ${currentResult.output.ifBlank { "exit ${currentResult.code}" }}"),
                )
            }
            val current = RootProxyState.normalize(currentResult.output)
            val alreadyApplied = priorState.getProperty(KEY_APPLIED) == "true"
            val previousAppliedValue = RootProxyState.normalize(priorState.getProperty(KEY_APPLIED_VALUE))
            val priorPrevious = RootProxyState.normalize(priorState.getProperty(KEY_PREVIOUS, ""))
            // Continue our earlier state only while the setting still holds our value, or when the
            // crash window left it unset and the original previous value was unset too. An empty
            // setting with a non-empty previous value is an external clear, not ours to undo.
            val previous = if (alreadyApplied && (current == previousAppliedValue || (current.isEmpty() && priorPrevious.isEmpty()))) {
                priorPrevious
            } else {
                current
            }
            // Carry a previously-applied value forward: if the process dies after this write-ahead
            // state is saved but before the put lands, the setting still holds that old value and
            // restore must recognize it as ours.
            val leftover = if (alreadyApplied && current == previousAppliedValue && previousAppliedValue != value) {
                previousAppliedValue
            } else {
                ""
            }
            val desired = Properties()
            desired.setProperty(KEY_APPLIED, "true")
            desired.setProperty(KEY_APPLIED_VALUE, value)
            desired.setProperty(KEY_PREVIOUS, previous)
            if (leftover.isNotEmpty()) desired.setProperty(KEY_LEFTOVER_VALUE, leftover)
            if (!saveState(desired)) {
                // No system change was made yet; previous state is still valid.
                return@withStateLock Result.failure(IllegalStateException("保存全局代理状态失败，已取消设置"))
            }
            val result = exec("settings put global http_proxy ${RootShell.shellQuote(value)}")
            if (result == null) {
                // No shell ran the command, so nothing changed on the system.
                restoreStateFile(priorState)
                return@withStateLock Result.failure(IllegalStateException("设置全局 HTTP 代理失败: root/rish 不可用"))
            }
            if (result.timedOut) {
                // A timed-out put is "outcome unknown": the value may have landed even though the
                // shell never returned. Verify before rolling the write-ahead state back.
                when (verifySettingEquals(value)) {
                    true -> {
                        info("root proxy: put timed out but $value landed; keeping state")
                        return@withStateLock Result.success(Unit)
                    }
                    false -> {
                        restoreStateFile(priorState)
                        return@withStateLock Result.failure(IllegalStateException("设置全局 HTTP 代理超时，系统值未改变"))
                    }
                    null -> {
                        // Verification also failed: do NOT roll the state file back, otherwise a
                        // landed put becomes untracked and restore() would no-op forever.
                        warn("root proxy: put timed out and verification failed; keeping write-ahead state for later restore")
                        return@withStateLock Result.failure(
                            IllegalStateException("设置全局 HTTP 代理超时，无法确认系统值（停止连接时将尝试恢复）"),
                        )
                    }
                }
            }
            if (result.code != 0) {
                // The put did not land (or failed): put the old state file back so later restores
                // do not reason from a target value the system never received.
                restoreStateFile(priorState)
                val reason = result.output.ifBlank { "exit ${result.code}" }
                return@withStateLock Result.failure(IllegalStateException("设置全局 HTTP 代理失败: $reason"))
            }
            info("root proxy: applied http_proxy=$value (previous=${previous.ifEmpty { "<none>" }})")
            Result.success(Unit)
        }
    }

    fun restore(): Result<Boolean> = withStateLock {
        recoveryGeneration.incrementAndGet()
        restoreLocked()
    }

    private fun restoreLocked(): Result<Boolean> {
        val state = loadState()
        if (state.getProperty(KEY_APPLIED) != "true") return Result.success(false)
        val appliedValue = RootProxyState.normalize(state.getProperty(KEY_APPLIED_VALUE, ""))
        val previous = RootProxyState.normalize(state.getProperty(KEY_PREVIOUS, ""))
        val leftover = RootProxyState.normalize(state.getProperty(KEY_LEFTOVER_VALUE, ""))
        val currentResult = exec("settings get global http_proxy")
            ?: return Result.failure(IllegalStateException("恢复系统 http_proxy 失败：root/rish 不可用"))
        if (currentResult.timedOut || currentResult.code != 0) {
            val reason = currentResult.output.ifBlank { "exit ${currentResult.code}" }
            return Result.failure(IllegalStateException("读取系统 http_proxy 失败: $reason"))
        }
        val current = currentResult.output
        when (RootProxyState.restoreAction(current, appliedValue, previous, leftover)) {
            RootProxyState.RestoreAction.RESTORE -> {
                val command = if (previous.isEmpty()) {
                    "settings put global http_proxy :0"
                } else {
                    "settings put global http_proxy ${RootShell.shellQuote(previous)}"
                }
                val result = exec(command)
                if (result == null) {
                    return Result.failure(IllegalStateException("恢复系统 http_proxy 失败: root/rish 不可用"))
                }
                if (result.timedOut) {
                    when (verifySettingEquals(previous)) {
                        true -> {
                            info("root proxy: restore put timed out but ${previous.ifEmpty { ":0" }} landed")
                            clearState()
                            return Result.success(true)
                        }
                        false -> {
                            return Result.failure(IllegalStateException("恢复系统 http_proxy 超时，系统值未改变"))
                        }
                        null -> {
                            return Result.failure(
                                IllegalStateException("恢复系统 http_proxy 超时，无法确认系统值（将保留状态以便重试）"),
                            )
                        }
                    }
                }
                if (result.code != 0) {
                    val reason = result.output.ifBlank { "exit ${result.code}" }
                    return Result.failure(IllegalStateException("恢复系统 http_proxy 失败: $reason"))
                }
                info("root proxy: restored http_proxy=${previous.ifEmpty { ":0" }}")
            }
            RootProxyState.RestoreAction.CLEAR_UNCHANGED -> {
                // Write-ahead state without the put landing (or already restored): nothing to change.
                info("root proxy: system http_proxy already at previous value, clearing state")
            }
            RootProxyState.RestoreAction.LEAVE_EXTERNAL -> {
                warn("root proxy: system http_proxy changed externally (${RootProxyState.normalize(current)}), leaving it untouched")
            }
        }
        clearState()
        return Result.success(true)
    }

    fun restoreQuietly() {
        restore().exceptionOrNull()?.let { warn("root proxy restore: ${it.readableMessage}") }
    }

    /** null when the verification get itself failed or timed out. */
    private fun verifySettingEquals(expected: String): Boolean? {
        val result = exec("settings get global http_proxy") ?: return null
        if (result.timedOut || result.code != 0) return null
        return RootProxyState.normalize(result.output) == RootProxyState.normalize(expected)
    }

    private fun <T> withStateLock(block: () -> T): T = synchronized(monitor) {
        val raf = try {
            RandomAccessFile(lockFile, "rw")
        } catch (e: Throwable) {
            warn("root proxy lock open: ${e.readableMessage}")
            null
        }
        val lock = raf?.let { file ->
            try {
                file.channel.lock()
            } catch (e: Throwable) {
                warn("root proxy lock: ${e.readableMessage}")
                null
            }
        }
        try {
            block()
        } finally {
            runCatching { lock?.release() }
            runCatching { raf?.close() }
        }
    }

    private fun loadState(): Properties {
        val properties = Properties()
        if (stateFile.isFile) {
            runCatching { stateFile.inputStream().use { properties.load(it) } }
                .onFailure { warn("root proxy state read: ${it.readableMessage}") }
        }
        return properties
    }

    private fun saveState(properties: Properties): Boolean {
        val temp = File(stateFile.parentFile, stateFile.name + ".tmp")
        return runCatching {
            temp.outputStream().use { properties.store(it, "root global HTTP proxy state") }
            if (!temp.renameTo(stateFile)) {
                stateFile.delete()
                if (!temp.renameTo(stateFile)) {
                    temp.copyTo(stateFile, overwrite = true)
                    temp.delete()
                }
            }
        }.fold(
            onSuccess = { true },
            onFailure = {
                warn("root proxy state write: ${it.readableMessage}")
                runCatching { temp.delete() }
                false
            },
        )
    }

    private fun clearState() {
        runCatching { stateFile.delete() }
    }

    private fun restoreStateFile(prior: Properties) {
        if (prior.isEmpty) {
            clearState()
        } else if (!saveState(prior)) {
            warn("root proxy: could not restore previous state file")
        }
    }

    companion object {
        private const val KEY_APPLIED = "applied"
        private const val KEY_PREVIOUS = "previous"
        private const val KEY_APPLIED_VALUE = "value"
        private const val KEY_LEFTOVER_VALUE = "leftover"

        // FileChannel.lock() throws OverlappingFileLockException between two instances in the same
        // JVM instead of blocking, so share one monitor per state path as the in-process layer.
        private val monitors = ConcurrentHashMap<String, Any>()

        private fun monitorFor(stateFile: File): Any {
            val key = runCatching { stateFile.canonicalPath }.getOrElse { stateFile.absolutePath }
            return monitors.computeIfAbsent(key) { Any() }
        }
    }
}
