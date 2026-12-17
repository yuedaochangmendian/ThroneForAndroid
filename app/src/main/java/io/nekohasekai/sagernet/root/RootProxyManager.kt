package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import java.io.File
import java.util.Properties

/**
 * Applies Android's global `http_proxy` setting to the mixed inbound through root su or
 * Shizuku rish, remembers the previous value and restores it when the connection stops.
 * State is a tiny properties file (rather than process-cached SharedPreferences) because the
 * service runs in :bg while the Root page's restore button runs in the main process.
 */
object RootProxyManager {

    private const val KEY_APPLIED = "applied"
    private const val KEY_PREVIOUS = "previous"
    private const val KEY_APPLIED_VALUE = "value"

    private fun stateFile(): File = File(app.filesDir, "root-proxy-state.properties")

    private fun loadState(): Properties {
        val properties = Properties()
        val file = stateFile()
        if (file.isFile) {
            runCatching { file.inputStream().use { properties.load(it) } }
                .onFailure { Logs.w("root proxy state read: ${it.readableMessage}") }
        }
        return properties
    }

    private fun saveState(properties: Properties) {
        val file = stateFile()
        val temp = File(file.parentFile, file.name + ".tmp")
        runCatching {
            temp.outputStream().use { properties.store(it, "root global HTTP proxy state") }
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) {
                    temp.copyTo(file, overwrite = true)
                    temp.delete()
                }
            }
        }.onFailure { Logs.w("root proxy state write: ${it.readableMessage}") }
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

    fun hasAppliedState(): Boolean = loadState().getProperty(KEY_APPLIED) == "true"

    /**
     * @return success when the global proxy now points at [host]:[port]; failure with a user-readable reason.
     */
    @Synchronized
    fun enable(host: String, port: Int): Result<Unit> {
        if (port !in 1..65535) return Result.failure(IllegalArgumentException("mixed 入站端口无效"))
        val value = formatProxyValue(host, port)
        val state = loadState()
        val currentResult = RootShell.exec("settings get global http_proxy")
            ?: return Result.failure(IllegalStateException("需要 root (su) 或 Shizuku rish 才能设置全局代理"))
        if (currentResult.code != 0 || currentResult.timedOut) {
            return Result.failure(IllegalStateException("读取系统 http_proxy 失败: ${currentResult.output.ifBlank { "exit ${currentResult.code}" }}"))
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
            ?: return Result.failure(IllegalStateException("需要 root (su) 或 Shizuku rish 才能设置全局代理"))
        if (result.code != 0 || result.timedOut) {
            return Result.failure(IllegalStateException("设置全局 HTTP 代理失败: ${result.output.ifBlank { "exit ${result.code}" }}"))
        }
        val updated = Properties()
        updated.setProperty(KEY_APPLIED, "true")
        updated.setProperty(KEY_APPLIED_VALUE, value)
        updated.setProperty(KEY_PREVIOUS, previous)
        saveState(updated)
        Logs.i("root proxy: applied http_proxy=$value (previous=${previous.ifEmpty { "<none>" }})")
        return Result.success(Unit)
    }

    /**
     * Restores the previous value if this app applied the proxy (or clears our state if another
     * component changed it meanwhile). Returns success(true) when something was restored/cleared,
     * success(false) when there was no saved state.
     */
    @Synchronized
    fun restore(): Result<Boolean> {
        val state = loadState()
        if (state.getProperty(KEY_APPLIED) != "true") return Result.success(false)
        val appliedValue = state.getProperty(KEY_APPLIED_VALUE, "")
        val previous = normalize(state.getProperty(KEY_PREVIOUS, ""))
        val currentResult = RootShell.exec("settings get global http_proxy")
        if (currentResult == null) {
            return Result.failure(IllegalStateException("恢复系统 http_proxy 失败：root/rish 不可用"))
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
                return Result.failure(IllegalStateException("恢复系统 http_proxy 失败: $reason"))
            }
        } else {
            Logs.w("root proxy: system http_proxy changed externally ($current), leaving it untouched")
        }
        clearState()
        return Result.success(true)
    }

    fun restoreQuietly() {
        runCatching { restore() }.onFailure { Logs.w("root proxy restore: ${it.readableMessage}") }
    }
}
