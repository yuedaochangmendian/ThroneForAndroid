package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Result of a shell command executed as root (su) or as shell through Shizuku's rish. */
data class RootExecResult(val code: Int, val output: String, val timedOut: Boolean = false)

/**
 * Root / Shizuku rish backend discovery and command execution.
 *
 * Only a real uid 0 `su` can start the auto_redirect/eBPF helpers; rish runs as the shell user
 * (uid 2000) through Shizuku and is sufficient for `settings put global http_proxy`.
 */
object RootShell {

    enum class Kind { ROOT, RISH, NONE }

    data class Availability(
        val kind: Kind,
        val rishPath: String? = null,
        val detail: String = "",
        /** True when a probe command timed out, so the result is inconclusive rather than a confirmed lack of root. */
        val timedOut: Boolean = false,
    )

    @Volatile
    private var cached: Availability? = null

    @Volatile
    private var noneCachedAtNanos: Long = 0L

    /** A negative probe result is re-tried after this short window instead of on every call. */
    private const val NONE_CACHE_TTL_NANOS = 8_000_000_000L

    private val suCandidates = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su",
    )

    private fun rishCandidates(): List<String> {
        val list = ArrayList<String>()
        val configured = runCatching { DataStore.rootRishPath.trim() }.getOrDefault("")
        if (configured.isNotEmpty()) list.add(configured)
        list.add("/data/local/tmp/rish")
        list.add("/system/bin/rish")
        list.add("/product/bin/rish")
        list.add("/data/local/bin/rish")
        list.add("rish")
        return list.distinct()
    }

    /** Finds a usable su executable (PATH first, then common Magisk/KernelSU/APatch locations). */
    fun findSu(): String? {
        val path = System.getenv("PATH").orEmpty()
        if (path.isNotEmpty()) {
            for (dir in path.split(':')) {
                if (dir.isEmpty()) continue
                val candidate = File(dir, "su")
                if (candidate.exists()) return candidate.absolutePath
            }
        }
        for (candidate in suCandidates) {
            if (File(candidate).exists()) return candidate
        }
        return null
    }

    /** Executes one command string with the cached/current backend; null when no backend is available. */
    fun exec(command: String, timeoutMs: Long = 15_000): RootExecResult? {
        val availability = probe()
        if (availability.kind == Kind.NONE) return null
        return when (availability.kind) {
            Kind.ROOT -> {
                val su = findSu() ?: "su"
                run(listOf(su, "-c", command), timeoutMs)
            }
            Kind.RISH -> {
                val rish = availability.rishPath ?: return null
                run(listOf("sh", rish, "-c", command), timeoutMs)
            }
            Kind.NONE -> null
        }
    }

    /** Probes root first, then rish; successful backends are cached until [invalidate]. */
    @Synchronized
    fun probe(force: Boolean = false): Availability {
        if (!force) {
            val current = cached
            if (current != null) {
                if (current.kind != Kind.NONE) return current
                if (System.nanoTime() - noneCachedAtNanos < NONE_CACHE_TTL_NANOS) return current
            }
        }
        val su = findSu()
        var anyTimedOut = false
        if (su != null) {
            val result = run(listOf(su, "-c", "id"), 20_000)
            if (result.timedOut) anyTimedOut = true
            if (!result.timedOut && result.code == 0 && Regex("\\buid=0\\b").containsMatchIn(result.output)) {
                val availability = Availability(Kind.ROOT, detail = result.output.lineSequence().firstOrNull().orEmpty())
                cached = availability
                return availability
            }
        }
        for (rish in rishCandidates()) {
            val result = run(listOf("sh", rish, "-c", "id"), 8_000)
            if (result.timedOut) anyTimedOut = true
            if (!result.timedOut && result.code == 0 && Regex("\\buid=").containsMatchIn(result.output)) {
                val availability = Availability(Kind.RISH, rishPath = rish, detail = result.output.lineSequence().firstOrNull().orEmpty())
                cached = availability
                return availability
            }
        }
        val none = Availability(Kind.NONE, timedOut = anyTimedOut)
        cached = none
        noneCachedAtNanos = System.nanoTime()
        return none
    }

    /** Requires real root (uid 0); throws with a clear message when only rish or nothing is available. */
    fun requireRootSu(): String {
        var availability = probe()
        if (availability.kind != Kind.ROOT) {
            // The :bg process is long-lived: a cached rish/none result may predate a later root grant
            // (for example the user accepting the su prompt after a rish-only connection started).
            availability = probe(force = true)
        }
        if (availability.kind != Kind.ROOT) {
            throw IllegalStateException(
                if (availability.kind == Kind.RISH) {
                    "该功能需要真正的 root (su, uid 0)，Shizuku/rish 仅支持全局 HTTP 代理"
                } else {
                    "未检测到 root (su)，请先在 Root 页面授权"
                }
            )
        }
        return findSu() ?: "su"
    }

    fun invalidate() {
        cached = null
        noneCachedAtNanos = 0L
    }

    private fun run(args: List<String>, timeoutMs: Long): RootExecResult {
        val process = try {
            ProcessBuilder(args).redirectErrorStream(true).start()
        } catch (e: Throwable) {
            return RootExecResult(-1, e.readableMessage)
        }
        val output = StringBuilder()
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        synchronized(output) {
                            if (output.length < 16_384) output.append(line).append('\n')
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }.apply {
            isDaemon = true
            start()
        }
        val timedOut = AtomicBoolean(false)
        val boundedTimeout = timeoutMs.coerceAtLeast(1L)
        var code = -1
        try {
            val finished = try {
                process.waitFor(boundedTimeout, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
            if (finished) {
                code = runCatching { process.exitValue() }.getOrDefault(-1)
            } else {
                timedOut.set(true)
                runCatching { process.destroy() }
                val graceful = try {
                    process.waitFor(500, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    false
                }
                if (!graceful) {
                    // su / rish prompts or a helper that ignores SIGTERM must not hang the caller.
                    runCatching { process.destroyForcibly() }
                    try {
                        process.waitFor(1_000, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
                code = runCatching { if (process.isAlive) -1 else process.exitValue() }.getOrDefault(-1)
            }
        } finally {
            runCatching { process.outputStream.close() }
        }
        // Let the reader drain the process's remaining output before closing its stream: closing
        // inputStream first can discard the last lines (e.g. `settings get` output or errors).
        reader.join(500)
        if (reader.isAlive) {
            runCatching { process.inputStream.close() }
            runCatching { process.errorStream.close() }
            reader.join(200)
        }
        val text = synchronized(output) { output.toString().trim() }
        Logs.d("RootShell ${args.joinToString(" ")} -> $code $text")
        return RootExecResult(code, text, timedOut.get())
    }

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
