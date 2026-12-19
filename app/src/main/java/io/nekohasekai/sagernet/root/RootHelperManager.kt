package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the uid 0 eBPF helper as an app_process child of `su`. The helper loads the same
 * libthrone.so, starts the eBPF helper instance and prints THRONE_ROOT_HELPER_READY; its
 * stdin pipe is held open while the service runs and closed to request a clean shutdown.
 *
 * The helper runs as uid 0, so a signal from this app is refused (EPERM): one that ignores the
 * closed stdin is killed through a root command that matches its command line, which carries the
 * unique config path of its start.
 */
object RootHelperManager {

    private const val READY_TIMEOUT_SECONDS = 30L
    private const val GRACEFUL_STOP_MILLIS = 2_000L
    private const val KILL_AS_ROOT_TIMEOUT_MILLIS = 5_000L

    private val lock = Any()

    @Volatile
    private var process: Process? = null

    /** The unique config path of [process]'s helper; identifies its processes for a root-side kill. */
    @Volatile
    private var runningMarker: String? = null

    private var onUnexpectedExit: ((String) -> Unit)? = null

    /** Bumped by every start and stop; an in-flight start whose generation changed aborts its own process. */
    private var startGeneration = 0L

    /** The process still waiting for THRONE_ROOT_HELPER_READY, so stop can cancel the wait. */
    private var starting: Starting? = null

    private class Starting(val process: Process, val ready: CountDownLatch, val marker: String)

    private class StartToken(
        val generation: Long,
        val oldProcess: Process?,
        val oldMarker: String?,
        val oldStarting: Starting?,
    )

    private fun beginStartLocked(): StartToken {
        startGeneration++
        val token = StartToken(startGeneration, process, runningMarker, starting)
        process = null
        runningMarker = null
        starting = null
        onUnexpectedExit = null
        return token
    }

    /**
     * Forwards one helper stdout line into the app log. The helper's sing-box lines carry their level
     * marker; warnings and worse are logged through Logs.w so they also survive the default warn log
     * level, the rest only with a verbose log level chosen by the user.
     */
    private fun logHelperLine(line: String) {
        val severe = line.contains("[Warning]") || line.contains("[Error]") ||
            line.contains("[Fatal]") || line.contains("[Panic]")
        if (severe) Logs.w("root-ebpf: $line") else Logs.i("root-ebpf: $line")
    }

    fun startEbpfHelper(onUnexpectedExit: ((String) -> Unit)? = null) {
        // Detach and stop any previous helper outside the lock: startup waits and graceful stop polls
        // must never block another start/stop call.
        val token = synchronized(lock) { beginStartLocked() }
        stopHandles(token.oldProcess, token.oldMarker, token.oldStarting)

        val config = RootEbpfConfig.build()
        val dir = File(app.filesDir, "root").apply { mkdirs() }
        // One config file per start (and per process): a previous start's cleanup can never delete the file this
        // one is about to hand to its helper, and the path identifies this helper's processes for a root-side kill.
        val configFile = File(dir, "ebpf-${android.os.Process.myPid()}-${token.generation}.json")
        val marker = configFile.absolutePath
        var started: Process? = null
        try {
            removeStaleConfigs(dir, configFile.name)
            writeConfigFile(configFile, config)
            val lib = File(app.applicationInfo.nativeLibraryDir, "libthrone.so")
            if (!lib.exists()) {
                throw IllegalStateException(app.getString(R.string.root_ebpf_helper_lib_missing, lib.absolutePath))
            }
            // Assignments must precede `exec` (a shell builtin, not an env wrapper); exec
            // replaces the su shell with app_process so killing it cannot orphan the helper.
            val command = "LD_LIBRARY_PATH=${RootShell.shellQuote(lib.parentFile?.absolutePath.orEmpty())}" +
                " CLASSPATH=${RootShell.shellQuote(app.applicationInfo.sourceDir)}" +
                " exec /system/bin/app_process /system/bin io.nekohasekai.sagernet.root.RootHelper" +
                " ${RootShell.shellQuote(lib.absolutePath)} ebpf ${RootShell.shellQuote(marker)}"
            Logs.i("root-ebpf: starting helper")
            val child = ProcessBuilder(RootShell.requireRootSu(), "-c", command)
                .redirectErrorStream(true)
                .start()
            started = child
            val ready = CountDownLatch(1)
            val readySeen = AtomicBoolean(false)
            val output = ArrayList<String>()
            val startup = Starting(child, ready, marker)
            val reader = Thread {
                try {
                    child.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            synchronized(output) {
                                output.add(line)
                                if (output.size > 30) output.removeAt(0)
                            }
                            logHelperLine(line)
                            if (line.contains("THRONE_ROOT_HELPER_READY")) {
                                readySeen.set(true)
                                ready.countDown()
                            }
                        }
                    }
                } catch (e: Throwable) {
                    Logs.w("root-ebpf output reader: ${e.readableMessage}")
                } finally {
                    ready.countDown()
                }
            }.apply {
                isDaemon = true
                name = "root-ebpf-log"
            }

            val registered = synchronized(lock) {
                if (startGeneration != token.generation) {
                    false
                } else {
                    starting = startup
                    true
                }
            }
            if (!registered) {
                ready.countDown()
                // The reader never started, so nothing would ever drain or close these pipes.
                closeStreams(child)
                stopProcess(child, graceful = false, marker = marker)
                throw IllegalStateException(app.getString(R.string.root_ebpf_helper_start_cancelled))
            }
            reader.start()
            val ok = try {
                ready.await(READY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                // The caller was cancelled (a stop while starting). Leave at once instead of finishing the wait;
                // as a cancellation this reaches the start's `catch (CancellationException)`, not its failure path.
                stopProcess(child, graceful = false, marker = marker)
                Thread.currentThread().interrupt()
                throw cancellation("eBPF root helper start interrupted", e)
            }
            val current = synchronized(lock) {
                startGeneration == token.generation && starting === startup
            }
            if (!current) {
                synchronized(lock) { if (starting === startup) starting = null }
                stopProcess(child, graceful = false, marker = marker)
                throw IllegalStateException(app.getString(R.string.root_ebpf_helper_start_cancelled))
            }
            if (!ok || !readySeen.get() || !child.isAlive) {
                // Give the reader a brief moment to flush the failure reason.
                runCatching { reader.join(500) }
                val tail = synchronized(output) { output.takeLast(8).joinToString(" | ") }
                synchronized(lock) { if (starting === startup) starting = null }
                stopProcess(child, graceful = false, marker = marker)
                throw IllegalStateException(
                    if (tail.isNotEmpty()) {
                        app.getString(R.string.root_ebpf_helper_start_failed_detail, tail)
                    } else {
                        app.getString(R.string.root_ebpf_helper_start_failed)
                    }
                )
            }
            val installed = synchronized(lock) {
                if (startGeneration != token.generation || starting !== startup) {
                    false
                } else {
                    starting = null
                    process = child
                    runningMarker = marker
                    this.onUnexpectedExit = onUnexpectedExit
                    true
                }
            }
            if (!installed) {
                stopProcess(child, graceful = false, marker = marker)
                throw IllegalStateException(app.getString(R.string.root_ebpf_helper_start_cancelled))
            }
            try {
                startSupervisor(child, reader, output)
            } catch (e: Throwable) {
                synchronized(lock) {
                    if (process === child) {
                        process = null
                        runningMarker = null
                        this.onUnexpectedExit = null
                    }
                }
                stopProcess(child, graceful = false, marker = marker)
                throw e
            }
        } catch (e: Throwable) {
            val child = started
            if (child != null) {
                synchronized(lock) {
                    if (starting?.process === child) starting = null
                    if (process === child) {
                        process = null
                        runningMarker = null
                        this.onUnexpectedExit = null
                    }
                }
                if (child.isAlive) stopProcess(child, graceful = false, marker = marker)
            }
            throw e
        } finally {
            // The Go helper unlinks the config right after reading it; remove it on every path too so
            // mixed inbound credentials never linger.
            runCatching { configFile.delete() }
            runCatching { File(dir, configFile.name + ".tmp").delete() }
        }
    }

    fun stopEbpfHelper() {
        val token = synchronized(lock) { beginStartLocked() }
        stopHandles(token.oldProcess, token.oldMarker, token.oldStarting)
    }

    private fun stopHandles(running: Process?, marker: String?, startup: Starting?) {
        val stopped = LinkedHashSet<Process>()
        if (startup != null) {
            // Wake a start waiting for READY immediately; the process is still launching, so force it.
            startup.ready.countDown()
            if (stopped.add(startup.process)) stopProcess(startup.process, graceful = false, marker = startup.marker)
        }
        if (running != null && stopped.add(running)) {
            stopProcess(running, graceful = true, marker = marker)
        }
    }

    /**
     * Closes stdin (the helper's shutdown request), waits for a graceful exit, then forces the
     * process. A uid 0 helper cannot be signalled from this app, so one still alive after
     * [Process.destroyForcibly] is killed through root by its command-line marker.
     */
    private fun stopProcess(target: Process, graceful: Boolean, marker: String? = null) {
        runCatching { target.outputStream.close() }
        if (graceful && target.isAlive) {
            awaitExit(target, GRACEFUL_STOP_MILLIS)
        }
        if (!target.isAlive) return
        runCatching { target.destroyForcibly() }
        if (target.isAlive) {
            if (marker != null) {
                killAsRoot(marker)
                awaitExit(target, GRACEFUL_STOP_MILLIS)
            }
            if (target.isAlive) {
                Logs.w("root-ebpf: helper is still running after a forced stop")
            }
        }
    }

    private fun awaitExit(target: Process, timeoutMillis: Long) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (target.isAlive && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    /**
     * Kills every process whose command line contains [marker] (this helper's unique config path)
     * through a root shell: `su` may fork the shell that `exec`s app_process, so the pid this app
     * holds is not always the helper's, and a uid 0 process refuses this app's own signals.
     *
     * The script's own command line contains the marker too, hence the self and parent skips. The
     * command lines are read with `cat`, whose own arguments do not carry the marker; a shell
     * builtin `read` cannot be used because it cannot take NUL-delimited input portably.
     */
    private fun killAsRoot(marker: String) {
        val quoted = RootShell.shellQuote(marker)
        val script = "for p in /proc/[0-9]*; do " +
            "pid=\${p#/proc/}; " +
            "[ \"\$pid\" = \"\$\$\" ] && continue; " +
            "[ \"\$pid\" = \"\$PPID\" ] && continue; " +
            "cmdline=\$(cat \"\$p/cmdline\" 2>/dev/null) || continue; " +
            "case \"\$cmdline\" in *$quoted*) kill -9 \"\$pid\" 2>/dev/null ;; esac; " +
            "done; true"
        val result = RootShell.exec(script, KILL_AS_ROOT_TIMEOUT_MILLIS)
        when {
            result == null -> Logs.w("root-ebpf: cannot kill the helper: no root backend")
            result.code != 0 -> Logs.w("root-ebpf: killing the helper as root failed: ${result.output}")
        }
    }

    private fun closeStreams(target: Process) {
        runCatching { target.inputStream.close() }
        runCatching { target.errorStream.close() }
        runCatching { target.outputStream.close() }
    }

    /**
     * Watches a running helper; an unexpected exit clears the cached reference, logs it and reports
     * the exit code/output tail so the service can fail instead of staying Connected with no data path.
     * An intentional stop clears [process] and [onUnexpectedExit] first, so it is not reported.
     */
    private fun startSupervisor(target: Process, reader: Thread, output: ArrayList<String>) {
        Thread {
            val exitCode = runCatching { target.waitFor() }.getOrNull()
            // The stdin pipe is this app's only handle on the helper's lifetime: let go of it once it is gone.
            runCatching { target.outputStream.close() }
            // Let the log reader drain the remaining lines before reading the tail.
            runCatching { reader.join(500) }
            var callback: ((String) -> Unit)? = null
            var tail = ""
            synchronized(lock) {
                if (process === target) {
                    process = null
                    runningMarker = null
                    tail = synchronized(output) { output.takeLast(8).joinToString(" | ") }
                    callback = onUnexpectedExit
                    onUnexpectedExit = null
                    Logs.w("root-ebpf: helper exited unexpectedly (code=$exitCode, output=$tail)")
                }
            }
            if (callback != null) {
                val detail = buildString {
                    append("code=").append(exitCode)
                    if (tail.isNotEmpty()) append(" ").append(tail)
                }
                runCatching { callback.invoke(detail) }
                    .onFailure { Logs.w("root-ebpf exit handler: ${it.readableMessage}") }
            }
        }.apply {
            isDaemon = true
            name = "root-ebpf-watch"
            start()
        }
    }

    /** Config files of earlier starts a killed process left behind; they may hold mixed inbound credentials. */
    private fun removeStaleConfigs(dir: File, keep: String) {
        val files = runCatching { dir.listFiles() }.getOrNull().orEmpty()
        for (file in files) {
            val name = file.name
            if (name == keep || name == "$keep.tmp") continue
            if (name.startsWith("ebpf-") && (name.endsWith(".json") || name.endsWith(".json.tmp"))) {
                runCatching { file.delete() }
            }
        }
    }

    /** Writes the config atomically (a half-written file must never reach the helper) and owner-only. */
    private fun writeConfigFile(file: File, content: String) {
        val temp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temp).use { stream ->
            stream.write(content.toByteArray(Charsets.UTF_8))
            stream.flush()
            stream.fd.sync()
        }
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }.onFailure { Logs.w("root-ebpf config permissions: ${it.readableMessage}") }
    }

    private fun cancellation(message: String, cause: Throwable): CancellationException =
        CancellationException(message).also { it.initCause(cause) }
}
