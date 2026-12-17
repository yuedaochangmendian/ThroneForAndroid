package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import java.io.File
import java.io.RandomAccessFile
import java.util.Properties

/**
 * Applies Android's global `http_proxy` setting to the mixed inbound through root su or
 * Shizuku rish, remembers the previous value and restores it when the connection stops.
 * State is a tiny properties file (rather than process-cached SharedPreferences) because the
 * service runs in :bg while the Root page's restore button runs in the main process.
 *
 * Both the state file and the global setting are a cross-process transaction: enable/restore
 * hold a [RandomAccessFile] channel lock on `root-proxy-state.lock` in addition to the JVM
 * monitor so the main process and :bg never interleave a read-modify-write.
 */
object RootProxyManager {

    private const val KEY_APPLIED = "applied"
    private const val KEY_PREVIOUS = "previous"
    private const val KEY_APPLIED_VALUE = "value"

    private fun stateFile(): File = File(app.filesDir, "root-proxy-state.properties")

    private fun lockFile(): File = File(app.filesDir, "root-proxy-state.lock")

    /**
     * Serializes state transitions across processes. Blocking file locks are safe here because
     * every command in the locked section is bounded by [RootShell.exec] timeouts; when the
     * filesystem refuses the lock we still run under the JVM monitor.
     */
    private inline fun <T> withStateLock(block: () -> T): T {
        val raf = try {
            RandomAccessFile(lockFile(), "rw")
        } catch (e: Throwable) {
            Logs.w("root proxy lock open: ${e.readableMessage}")
            return block()
        }
        try {
            val lock = try {
                raf.channel.lock()
            } catch (e: Throwable) {
                Logs.w("root proxy lock: ${e.readableMessage}")
                null
            }
            try {
                return block()
            } finally {
                runCatching { lock?.release() }
            }
        } finally {
            runCatching { raf.close() }
        }
    }

    private fun loadState(): Properties {
        val properties = Properties()
        val file = stateFile()
        if (file.isFile) {
            runCatching { file.inputStream().use { properties.load(it) } }
                .onFailure { Logs.w("root proxy state read: ${it.readableMessage}") }
        }
        return properties
    }

    private fun saveState(properties: Properties): Boolean {
        val file = stateFile()
        val temp = File(file.parentFile, file.name + ".tmp")
        return runCatching {
            temp.outputStream().use { properties.store(it, "root global HTTP proxy state") }
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) {
                    temp.copyTo(file, overwrite = true)
                    temp.delete()
                }
            }
        }.fold(
            onSuccess = { true },
            onFailure = {
                Logs.w("root proxy state write: ${it.readableMessage}")
                runCatching { temp.delete() }
                false
            },
        )
    }

    private fun clearState() {
        runCatching { stateFile().delete() }
    }

    private fun normalize(value: String?): String {
        val text = value?.trim().orEmpty()
        if (text.equals("null", ignoreCase = true) || text == ":0") return ""
        return text
    }

    private fun formatProxyValue(host: String, port: Int): String {
        val cleaned = host.trim().removePrefix("[").removeSuffix("]")
        return if (cleaned.contains(':')) "[$cleaned]:$port" else "$cleaned:$port"
    }

    /**
     * @return success when the global proxy now points at [host]:[port]; failure with a user-readable reason.
     */
    @Synchronized
    fun enable(host: String, port: Int): Result<Unit> {
        if (port !in 1..65535) return Result.failure(IllegalArgumentException("mixed 入站端口无效"))
        return withStateLock {
            val value = formatProxyValue(host, port)
            val state = loadState()
            val currentResult = RootShell.exec("settings get global http_proxy")
                ?: return@withStateLock Result.failure(IllegalStateException("需要 root (su) 或 Shizuku rish 才能设置全局代理"))
            if (currentResult.code != 0 || currentResult.timedOut) {
                return@withStateLock Result.failure(IllegalStateException("读取系统 http_proxy 失败: ${currentResult.output.ifBlank { "exit ${currentResult.code}" }}"))
            }
            val current = normalize(currentResult.output)
            val alreadyApplied = state.getProperty(KEY_APPLIED) == "true"
            val previousAppliedValue = state.getProperty(KEY_APPLIED_VALUE, "")
            val previous = if (alreadyApplied && (current.isEmpty() || current == previousAppliedValue)) {
                state.getProperty(KEY_PREVIOUS, "")
            } else {
                current
            }
            val result = RootShell.exec("settings put global http_proxy ${RootShell.shellQuote(value)}")
                ?: return@withStateLock Result.failure(IllegalStateException("需要 root (su) 或 Shizuku rish 才能设置全局代理"))
            if (result.code != 0 || result.timedOut) {
                return@withStateLock Result.failure(IllegalStateException("设置全局 HTTP 代理失败: ${result.output.ifBlank { "exit ${result.code}" }}"))
            }
            val updated = Properties()
            updated.setProperty(KEY_APPLIED, "true")
            updated.setProperty(KEY_APPLIED_VALUE, value)
            updated.setProperty(KEY_PREVIOUS, previous)
            if (!saveState(updated)) {
                // Without persisted state we could never restore the user's original value, so
                // undo the setting we just wrote (back to what this call observed).
                val rollbackCommand = if (current.isEmpty()) {
                    "settings put global http_proxy :0"
                } else {
                    "settings put global http_proxy ${RootShell.shellQuote(current)}"
                }
                val rollback = runCatching { RootShell.exec(rollbackCommand) }.getOrNull()
                if (rollback == null || rollback.code != 0 || rollback.timedOut) {
                    Logs.w("root proxy: state save failed and rollback failed (${rollback?.output?.ifBlank { "exit ${rollback.code}" } ?: "root/rish unavailable"})")
                } else {
                    Logs.w("root proxy: state save failed, rolled back http_proxy to ${current.ifEmpty { ":0" }}")
                }
                return@withStateLock Result.failure(IllegalStateException("保存全局代理状态失败，已恢复原设置"))
            }
            Logs.i("root proxy: applied http_proxy=$value (previous=${previous.ifEmpty { "<none>" }})")
            Result.success(Unit)
        }
    }

    /**
     * Restores the previous value if this app applied the proxy (or clears our state if another
     * component changed it meanwhile). Returns success(true) when something was restored/cleared,
     * success(false) when there was no saved state.
     */
    @Synchronized
    fun restore(): Result<Boolean> {
        return withStateLock {
            val state = loadState()
            if (state.getProperty(KEY_APPLIED) != "true") return@withStateLock Result.success(false)
            val appliedValue = state.getProperty(KEY_APPLIED_VALUE, "")
            val previous = normalize(state.getProperty(KEY_PREVIOUS, ""))
            val currentResult = RootShell.exec("settings get global http_proxy")
            if (currentResult == null) {
                return@withStateLock Result.failure(IllegalStateException("恢复系统 http_proxy 失败：root/rish 不可用"))
            }
            val current = normalize(currentResult.output)
            // Only touch the setting while it is still ours (or unreadable): never clobber a later manual/other-app change.
            if (currentResult.code != 0 || current.isEmpty() || current == appliedValue) {
                val command = if (previous.isEmpty()) {
                    "settings put global http_proxy :0"
                } else {
                    "settings put global http_proxy ${RootShell.shellQuote(previous)}"
                }
                val result = RootShell.exec(command)
                if (result == null || result.code != 0 || result.timedOut) {
                    val reason = result?.output?.ifBlank { "exit ${result.code}" } ?: "root/rish 不可用"
                    return@withStateLock Result.failure(IllegalStateException("恢复系统 http_proxy 失败: $reason"))
                }
            } else {
                Logs.w("root proxy: system http_proxy changed externally ($current), leaving it untouched")
            }
            clearState()
            Result.success(true)
        }
    }

    fun restoreQuietly() {
        runCatching { restore() }
            .onFailure { Logs.w("root proxy restore: ${it.readableMessage}") }
            .getOrNull()?.exceptionOrNull()?.let { Logs.w("root proxy restore: ${it.readableMessage}") }
    }
}
