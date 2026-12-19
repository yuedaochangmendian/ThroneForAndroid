package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnIoDispatcher
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
 *
 * The connection that applies the proxy also holds an exclusive lock on `root-proxy-connection.lock`
 * until it restores the setting or its process ends. The kernel drops that lock however the holder
 * exits, so a startup recovery tells a live connection from a proxy a stopped or killed one left
 * behind without trusting a pid, which outlives the process it named.
 */
object RootProxyManager {

    private val transactions by lazy {
        val dir = app.filesDir
        RootProxyTransactions(
            stateFile = File(dir, "root-proxy-state.properties"),
            lockFile = File(dir, "root-proxy-state.lock"),
            leaseFile = File(dir, "root-proxy-connection.lock"),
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
     * Called once in every process's Application.onCreate. A global http_proxy left behind by a
     * crash or force-stop is restored unless a live connection still holds the proxy lease, so a
     * fresh main process never steals an active connection's proxy.
     */
    fun scheduleStartupRecovery() {
        val token = transactions.beginStartupRecovery()
        runOnIoDispatcher { transactions.recoverStartup(token) }
    }
}

/**
 * The state-file + `settings` transaction behind [RootProxyManager], with the shell and files
 * injected so the timeout/verification paths can be unit-tested without root or Android.
 *
 * The connection lease is only ever taken and released under the state lock, and never waited for
 * under it: a connection that is stopping can always take the state lock, restore the setting and
 * give the lease up, and a start that finds the lease taken fails at once.
 */
internal class RootProxyTransactions(
    private val stateFile: File,
    private val lockFile: File,
    private val leaseFile: File = File(lockFile.absoluteFile.parentFile ?: File("."), "root-proxy-connection.lock"),
    private val exec: (String) -> RootExecResult?,
    private val info: (String) -> Unit = {},
    private val warn: (String) -> Unit = {},
) {

    private val monitor = monitorFor(lockFile)
    private val recoveryGeneration = AtomicLong(0)

    // Only written under the state lock, except for the release in restore()'s catch, which runs when that
    // lock could not be opened: no other attempt can mutate them then, since every mutation needs the lock.
    @Volatile
    private var leaseChannel: RandomAccessFile? = null

    @Volatile
    private var lease: FileLock? = null

    init {
        runCatching { stateFile.parentFile?.mkdirs() }
    }

    fun beginStartupRecovery(): Long = recoveryGeneration.get()

    fun recoverStartup(token: Long) {
        runCatching {
            withStateLock {
                if (recoveryGeneration.get() != token) {
                    info("root proxy startup recovery superseded")
                    return@withStateLock
                }
                if (leaseIsHeld()) {
                    info("root proxy startup recovery skipped: a connection holds the proxy lease")
                    return@withStateLock
                }
                restoreLocked().exceptionOrNull()?.let {
                    warn("root proxy startup recovery: ${it.readableMessage}")
                }
            }
        }.onFailure { warn("root proxy startup recovery: ${it.readableMessage}") }
    }

    /** @return success when the global proxy now points at [host]:[port]; failure with a user-readable reason. */
    fun enable(host: String, port: Int): Result<Unit> {
        if (port !in 1..65535) return Result.failure(IllegalArgumentException("mixed 入站端口无效"))
        return try {
            withStateLock { enableLocked(host, port) }
        } catch (e: Throwable) {
            // The state lock could not be taken: a transaction never runs without it.
            Result.failure(e)
        }
    }

    private fun enableLocked(host: String, port: Int): Result<Unit> {
        // A second connection must not take the system setting while the one that applied it is still running.
        if (!tryAcquireLease()) {
            return Result.failure(IllegalStateException("另一个连接已持有全局 HTTP 代理，请先停止该连接"))
        }
        // Whether this call keeps the lease: only when the setting may now be (or become) ours. Released in the
        // `finally`, under the state lock, so the next attempt already sees it free.
        var owns = false
        try {
            val value = RootProxyState.formatProxyValue(host, port)
            // A damaged state file must not pass for "no state": that would record the current setting, even when it
            // is a proxy this app left behind, as the value to restore. Start a new one instead (see `previous`).
            val priorState = loadState() ?: Properties().also {
                warn("root proxy: state file unreadable, starting a new one")
            }
            val currentResult = exec("settings get global http_proxy")
                ?: return Result.failure(IllegalStateException("需要 root (su) 或 Shizuku rish 才能设置全局代理"))
            if (currentResult.timedOut || currentResult.code != 0) {
                return Result.failure(
                    IllegalStateException("读取系统 http_proxy 失败: ${currentResult.output.ifBlank { "exit ${currentResult.code}" }}"),
                )
            }
            val current = RootProxyState.normalize(currentResult.output)
            val alreadyApplied = priorState.getProperty(KEY_APPLIED) == "true"
            val previousAppliedValue = RootProxyState.normalize(priorState.getProperty(KEY_APPLIED_VALUE))
            val priorPrevious = RootProxyState.normalize(priorState.getProperty(KEY_PREVIOUS, ""))
            val previous = when {
                // Continue our earlier state only while the setting still holds our value, or when the
                // crash window left it unset and the original previous value was unset too. An empty
                // setting with a non-empty previous value is an external clear, not ours to undo.
                alreadyApplied && (current == previousAppliedValue || (current.isEmpty() && priorPrevious.isEmpty())) ->
                    priorPrevious
                // Nothing records what was there before, and the setting already points at the value this call
                // writes: it is a proxy of this app's own (state lost or unreadable), so restoring it later would
                // leave a dead proxy behind instead of undoing anything.
                !alreadyApplied && current == value -> ""
                else -> current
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
                return Result.failure(IllegalStateException("保存全局代理状态失败，已取消设置"))
            }
            // The state file now describes a change this call makes, so a pending startup recovery must not run
            // after it. A path that leaves nothing of this attempt puts the token back, which lets that recovery
            // still clean up what an earlier crash left.
            val pendingRecovery = recoveryGeneration.get()
            recoveryGeneration.set(pendingRecovery + 1)
            val result = exec("settings put global http_proxy ${RootShell.shellQuote(value)}")
            if (result == null) {
                // No shell ran the command, so nothing changed on the system.
                restoreStateFile(priorState)
                recoveryGeneration.set(pendingRecovery)
                return Result.failure(IllegalStateException("设置全局 HTTP 代理失败: root/rish 不可用"))
            }
            if (result.timedOut) {
                // A timed-out put is "outcome unknown": the value may have landed even though the
                // shell never returned. Verify before rolling the write-ahead state back.
                when (verifySettingEquals(value)) {
                    true -> {
                        info("root proxy: put timed out but $value landed; keeping state")
                        owns = true
                        return Result.success(Unit)
                    }
                    false -> {
                        // The value is not there yet, but killing su does not kill the `settings` child it started, which
                        // can still land the put afterwards. Keep the write-ahead state and the lease (so no startup
                        // recovery races that late put) and let this connection's own restore decide: it tells "never
                        // landed" (system value == previous) from "landed late" (== our value).
                        warn("root proxy: put timed out and the system value is not ours yet; keeping write-ahead state")
                        owns = true
                        return Result.failure(
                            IllegalStateException("设置全局 HTTP 代理超时，系统值暂未改变（保留状态，停止连接时将尝试恢复）"),
                        )
                    }
                    null -> {
                        // Verification also failed: do NOT roll the state file back, otherwise a
                        // landed put becomes untracked and restore() would no-op forever.
                        warn("root proxy: put timed out and verification failed; keeping write-ahead state for later restore")
                        owns = true
                        return Result.failure(
                            IllegalStateException("设置全局 HTTP 代理超时，无法确认系统值（停止连接时将尝试恢复）"),
                        )
                    }
                }
            }
            if (result.code != 0) {
                // The put did not land (or failed): put the old state file back so later restores
                // do not reason from a target value the system never received.
                restoreStateFile(priorState)
                recoveryGeneration.set(pendingRecovery)
                val reason = result.output.ifBlank { "exit ${result.code}" }
                return Result.failure(IllegalStateException("设置全局 HTTP 代理失败: $reason"))
            }
            info("root proxy: applied http_proxy=$value (previous=${previous.ifEmpty { "<none>" }})")
            owns = true
            return Result.success(Unit)
        } finally {
            if (!owns) releaseLease()
        }
    }

    fun restore(): Result<Boolean> = try {
        withStateLock {
            try {
                recoveryGeneration.incrementAndGet()
                if (leaseHeldByAnotherConnection()) {
                    return@withStateLock Result.failure(
                        IllegalStateException("全局 HTTP 代理正由运行中的连接持有，请先停止该连接"),
                    )
                }
                restoreLocked()
            } finally {
                // Inside the lock, so a connection that enables next already sees the lease free.
                releaseLease()
            }
        }
    } catch (e: Throwable) {
        // The state lock could not be opened. The connection is over, and holding the lease would keep every later
        // startup recovery from healing the proxy this call could not restore: give it up. No other attempt can be
        // mid-transaction here, since taking the state lock is what every mutation needs.
        releaseLease()
        Result.failure(e)
    }

    private fun restoreLocked(): Result<Boolean> {
        val state = loadState()
        if (state == null) {
            quarantineStateFile()
            return Result.failure(
                IllegalStateException("全局代理状态文件已损坏，无法判断系统代理是否由本应用设置（已隔离该文件，请在系统设置中检查代理）"),
            )
        }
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

    /**
     * Gives up this instance's connection lease without restoring anything, the way a process that
     * died would: the kernel drops a lock its holder can no longer keep, and what is left of the
     * proxy is stale state a later recovery may heal. For tests; production code restores instead.
     */
    internal fun releaseConnectionLease() {
        releaseLease()
    }

    /** null when the verification get itself failed or timed out. */
    private fun verifySettingEquals(expected: String): Boolean? {
        val result = exec("settings get global http_proxy") ?: return null
        if (result.timedOut || result.code != 0) return null
        return RootProxyState.normalize(result.output) == RootProxyState.normalize(expected)
    }

    /**
     * Takes the connection lease for this instance if nothing holds it. Only one connection may own the
     * system setting, and a process keeps the lock until [releaseLease] or its own death: the kernel
     * releases it on any exit.
     */
    private fun tryAcquireLease(): Boolean {
        val held = lease
        if (held != null && held.isValid) return true
        if (held != null) releaseLease()
        val file = try {
            RandomAccessFile(leaseFile, "rw")
        } catch (e: Throwable) {
            warn("root proxy lease open: ${e.readableMessage}")
            return false
        }
        val lock = try {
            file.channel.tryLock()
        } catch (_: OverlappingFileLockException) {
            null // held by another instance in this process
        } catch (e: Throwable) {
            warn("root proxy lease: ${e.readableMessage}")
            null
        }
        if (lock == null) {
            runCatching { file.close() }
            return false
        }
        leaseChannel = file
        lease = lock
        return true
    }

    private fun releaseLease() {
        val lock = lease
        val file = leaseChannel
        lease = null
        leaseChannel = null
        runCatching { lock?.release() }
        runCatching { file?.close() }
    }

    /** True while a live process holds the connection lease, so a startup recovery must leave the setting alone. */
    private fun leaseIsHeld(): Boolean {
        val file = try {
            RandomAccessFile(leaseFile, "rw")
        } catch (e: Throwable) {
            // No file to lock: no connection can hold it either.
            warn("root proxy lease probe open: ${e.readableMessage}")
            return false
        }
        try {
            val probe = file.channel.tryLock()
            if (probe == null) return true
            probe.release()
            return false
        } catch (_: OverlappingFileLockException) {
            return true // held by this process: its connection is running
        } catch (e: Throwable) {
            // Indeterminate: clobbering a live connection's proxy is the worse mistake.
            warn("root proxy lease probe failed, assuming a connection holds it: ${e.readableMessage}")
            return true
        } finally {
            runCatching { file.close() }
        }
    }

    /** A restore must not undo the setting of a connection that is still running, this instance's own excepted. */
    private fun leaseHeldByAnotherConnection(): Boolean {
        val own = lease
        if (own != null && own.isValid) return false
        return leaseIsHeld()
    }

    private fun <T> withStateLock(block: () -> T): T = synchronized(monitor) {
        val raf = try {
            RandomAccessFile(lockFile, "rw")
        } catch (e: Throwable) {
            throw IllegalStateException("无法打开全局代理状态锁: ${e.readableMessage}", e)
        }
        val lock = try {
            raf.channel.lock()
        } catch (e: Throwable) {
            runCatching { raf.close() }
            throw IllegalStateException("无法锁定全局代理状态: ${e.readableMessage}", e)
        }
        try {
            block()
        } finally {
            runCatching { lock.release() }
            runCatching { raf.close() }
        }
    }

    /**
     * The saved state, or null when the file exists but cannot be read: a damaged file must never pass for
     * "no state", which would make a restore silently do nothing and an enable forget the previous value.
     */
    private fun loadState(): Properties? {
        if (!stateFile.isFile) return Properties()
        val properties = Properties()
        val read = runCatching { stateFile.inputStream().use { properties.load(it) } }
        if (read.isFailure) {
            warn("root proxy state read: ${read.exceptionOrNull()?.readableMessage}")
            return null
        }
        if (properties.getProperty(KEY_APPLIED) == "true" && properties.getProperty(KEY_APPLIED_VALUE).isNullOrBlank()) {
            warn("root proxy state is truncated: applied without a value")
            return null
        }
        return properties
    }

    private fun saveState(properties: Properties): Boolean {
        val temp = File(stateFile.parentFile, stateFile.name + ".tmp")
        return runCatching {
            FileOutputStream(temp).use { stream ->
                properties.store(stream, "root global HTTP proxy state")
                stream.fd.sync()
            }
            try {
                Files.move(temp.toPath(), stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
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

    /** Moves a state file that cannot be read out of the way, so the next enable writes a sound one. */
    private fun quarantineStateFile() {
        val target = File(stateFile.parentFile, stateFile.name + ".corrupt")
        runCatching { Files.move(stateFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            .onFailure { warn("root proxy state quarantine: ${it.readableMessage}") }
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
        // JVM instead of blocking, so share one monitor per lock path as the in-process layer.
        private val monitors = ConcurrentHashMap<String, Any>()

        private fun monitorFor(lockFile: File): Any {
            val key = runCatching { lockFile.canonicalPath }.getOrElse { lockFile.absolutePath }
            return monitors.computeIfAbsent(key) { Any() }
        }
    }
}
