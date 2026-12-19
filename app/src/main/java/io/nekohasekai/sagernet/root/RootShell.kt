package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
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

    /** The last probe result, valid for its TTL; what [probe] answers from. */
    @Volatile
    private var cached: Availability? = null

    @Volatile
    private var cachedAtNanos: Long = 0L

    /**
     * The last backend that answered, kept until [invalidate] so a command never pays for (or waits on) a
     * fresh probe in the middle of a transaction. A revoked grant surfaces as a failing command, and
     * [requireRootSu] re-validates before anything is started.
     */
    @Volatile
    private var backend: Availability? = null

    /** A negative probe result is re-tried after this short window instead of on every call. */
    private const val NONE_CACHE_TTL_NANOS = 8_000_000_000L

    /**
     * A positive result is re-checked after this window: a grant can be revoked (the manager's per-app
     * toggle, a policy change) while the long-lived :bg process keeps the cached answer, and a stale ROOT
     * would only surface as a helper that cannot start, up to 30 s later.
     */
    private const val POSITIVE_CACHE_TTL_NANOS = 30_000_000_000L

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

    /** Executes one command string with the last known backend; null when no backend is available. */
    fun exec(command: String, timeoutMs: Long = 15_000): RootExecResult? {
        val availability = backend ?: probe().takeIf { it.kind != Kind.NONE } ?: return null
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

    /** Probes root first, then rish; a result is cached until [invalidate] or its TTL runs out. */
    @Synchronized
    fun probe(force: Boolean = false): Availability {
        if (!force) {
            val current = cached
            if (current != null) {
                val ttl = if (current.kind == Kind.NONE) NONE_CACHE_TTL_NANOS else POSITIVE_CACHE_TTL_NANOS
                if (System.nanoTime() - cachedAtNanos in 0 until ttl) return current
            }
        }
        val su = findSu()
        var anyTimedOut = false
        if (su != null) {
            val result = run(listOf(su, "-c", "id"), 20_000)
            if (result.timedOut) anyTimedOut = true
            if (!result.timedOut && result.code == 0 && Regex("\\buid=0\\b").containsMatchIn(result.output)) {
                return cache(Availability(Kind.ROOT, detail = result.output.lineSequence().firstOrNull().orEmpty()))
            }
        }
        for (rish in rishCandidates()) {
            val result = run(listOf("sh", rish, "-c", "id"), 8_000)
            if (result.timedOut) anyTimedOut = true
            if (!result.timedOut && result.code == 0 && Regex("\\buid=").containsMatchIn(result.output)) {
                // A su probe that timed out (an unanswered prompt) says nothing about uid 0: carry the flag so
                // callers do not treat this rish answer as "no root" and disable the features that need it.
                return cache(
                    Availability(
                        Kind.RISH,
                        rishPath = rish,
                        detail = result.output.lineSequence().firstOrNull().orEmpty(),
                        timedOut = anyTimedOut,
                    )
                )
            }
        }
        return cache(Availability(Kind.NONE, timedOut = anyTimedOut))
    }

    private fun cache(availability: Availability): Availability {
        // A probe whose waits were interrupted (a start the user cancelled) says nothing about the device:
        // every command it ran was torn down at once. Keep that verdict out of the cache, so the next
        // caller probes for real instead of reading "no root" for the whole TTL.
        if (Thread.currentThread().isInterrupted) return availability
        cached = availability
        cachedAtNanos = System.nanoTime()
        if (availability.kind != Kind.NONE) backend = availability
        return availability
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
                when {
                    availability.timedOut -> app.getString(R.string.root_su_probe_timeout)
                    availability.kind == Kind.RISH -> app.getString(R.string.root_su_required_rish_only)
                    else -> app.getString(R.string.root_su_required)
                }
            )
        }
        return findSu() ?: "su"
    }

    fun invalidate() {
        cached = null
        cachedAtNanos = 0L
        backend = null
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
                // A cancelled caller (runInterruptible) interrupts the wait: the command is torn down below.
                Thread.currentThread().interrupt()
                false
            }
            if (finished) {
                code = runCatching { process.exitValue() }.getOrDefault(-1)
            } else {
                timedOut.set(true)
                // Only su itself is signalled here. Its `settings` child runs as root, so this app cannot
                // signal it, and it must not be killed as a process group either: `su -c` shares the app's
                // own group, and killing that group would take the app down. A child that outlives su can
                // therefore still land its command, which is why the proxy transaction keeps its write-ahead
                // state (and its lease) after a timed-out put, so a late landing stays tracked and is
                // undone by the connection's own restore.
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
        // The joins must not throw when this thread was interrupted for cancellation.
        runCatching { reader.join(500) }
        if (reader.isAlive) {
            runCatching { process.inputStream.close() }
            runCatching { process.errorStream.close() }
            runCatching { reader.join(200) }
        }
        val text = synchronized(output) { output.toString().trim() }
        Logs.d("RootShell ${args.joinToString(" ")} -> $code $text")
        return RootExecResult(code, text, timedOut.get())
    }

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
