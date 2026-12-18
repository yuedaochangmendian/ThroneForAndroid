package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the uid 0 eBPF helper as an app_process child of `su`. The helper loads the same
 * libthrone.so, starts the eBPF helper instance and prints THRONE_ROOT_HELPER_READY; its
 * stdin pipe is held open while the service runs and closed to request a clean shutdown.
 */
object RootHelperManager {

    private val lock = Any()

    @Volatile
    private var process: Process? = null

    private var onUnexpectedExit: ((String) -> Unit)? = null

    /** Bumped by every start and stop; an in-flight start whose generation changed aborts its own process. */
    private var startGeneration = 0L

    /** The process still waiting for THRONE_ROOT_HELPER_READY, so stop can cancel the wait. */
    private var starting: Starting? = null

    private class Starting(val process: Process, val ready: CountDownLatch)

    private class StartToken(
        val generation: Long,
        val oldProcess: Process?,
        val oldStarting: Starting?,
    )

    private fun beginStartLocked(): StartToken {
        startGeneration++
        val token = StartToken(startGeneration, process, starting)
        process = null
        starting = null
        onUnexpectedExit = null
        return token
    }

    fun startEbpfHelper(onUnexpectedExit: ((String) -> Unit)? = null) {
        // Detach and stop any previous helper outside the lock: startup waits and graceful stop polls
        // must never block another start/stop call.
        val token = synchronized(lock) { beginStartLocked() }
        stopHandles(token.oldProcess, token.oldStarting)

        val config = RootEbpfConfig.build()
        val dir = File(app.filesDir, "root").apply { mkdirs() }
        val configFile = File(dir, "ebpf.json")
        var started: Process? = null
        try {
            writeConfigFile(configFile, config)
            val lib = File(app.applicationInfo.nativeLibraryDir, "libthrone.so")
            if (!lib.exists()) {
                throw IllegalStateException("未找到内核库 ${lib.absolutePath}")
            }
            // Assignments must precede `exec` (a shell builtin, not an env wrapper); exec
            // replaces the su shell with app_process so killing it cannot orphan the helper.
            val command = "LD_LIBRARY_PATH=${RootShell.shellQuote(lib.parentFile?.absolutePath.orEmpty())}" +
                " CLASSPATH=${RootShell.shellQuote(app.applicationInfo.sourceDir)}" +
                " exec /system/bin/app_process /system/bin io.nekohasekai.sagernet.root.RootHelper" +
                " ${RootShell.shellQuote(lib.absolutePath)} ebpf ${RootShell.shellQuote(configFile.absolutePath)}"
            Logs.i("root-ebpf: starting helper")
            val child = ProcessBuilder(RootShell.requireRootSu(), "-c", command)
                .redirectErrorStream(true)
                .start()
            started = child
            val ready = CountDownLatch(1)
            val readySeen = AtomicBoolean(false)
            val output = ArrayList<String>()
            val startup = Starting(child, ready)
            val reader = Thread {
                try {
                    child.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            synchronized(output) {
                                output.add(line)
                                if (output.size > 30) output.removeAt(0)
                            }
                            Logs.i("root-ebpf: $line")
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
                stopProcess(child, graceful = false)
                throw IllegalStateException("eBPF root helper 启动已取消")
            }
            reader.start()
            val ok = try {
                ready.await(30, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                false
            }
            val current = synchronized(lock) {
                startGeneration == token.generation && starting === startup
            }
            if (!current) {
                synchronized(lock) { if (starting === startup) starting = null }
                stopProcess(child, graceful = false)
                throw IllegalStateException("eBPF root helper 启动已取消")
            }
            if (!ok || !readySeen.get() || !child.isAlive) {
                // Give the reader a brief moment to flush the failure reason.
                reader.join(500)
                val tail = synchronized(output) { output.takeLast(8).joinToString(" | ") }
                synchronized(lock) { if (starting === startup) starting = null }
                stopProcess(child, graceful = false)
                throw IllegalStateException(
                    if (tail.isNotEmpty()) "eBPF root helper 启动失败: $tail"
                    else "eBPF root helper 启动失败：请确认已授予 root 且内核支持 eBPF/cgroup v2"
                )
            }
            val installed = synchronized(lock) {
                if (startGeneration != token.generation || starting !== startup) {
                    false
                } else {
                    starting = null
                    process = child
                    this.onUnexpectedExit = onUnexpectedExit
                    true
                }
            }
            if (!installed) {
                stopProcess(child, graceful = false)
                throw IllegalStateException("eBPF root helper 启动已取消")
            }
            try {
                startSupervisor(child, reader, output)
            } catch (e: Throwable) {
                synchronized(lock) {
                    if (process === child) {
                        process = null
                        this.onUnexpectedExit = null
                    }
                }
                stopProcess(child, graceful = false)
                throw e
            }
        } catch (e: Throwable) {
            val child = started
            if (child != null) {
                synchronized(lock) {
                    if (starting?.process === child) starting = null
                    if (process === child) {
                        process = null
                        this.onUnexpectedExit = null
                    }
                }
                if (child.isAlive) stopProcess(child, graceful = false)
            }
            throw e
        } finally {
            // The Go helper unlinks the config right after reading it; remove it on every path too so
            // mixed inbound credentials never linger.
            runCatching { configFile.delete() }
        }
    }

    fun stopEbpfHelper() {
        val token = synchronized(lock) { beginStartLocked() }
        stopHandles(token.oldProcess, token.oldStarting)
    }

    private fun stopHandles(running: Process?, startup: Starting?) {
        val stopped = LinkedHashSet<Process>()
        if (startup != null) {
            // Wake a start waiting for READY immediately; the process is still launching, so force it.
            startup.ready.countDown()
            if (stopped.add(startup.process)) stopProcess(startup.process, graceful = false)
        }
        if (running != null && stopped.add(running)) {
            stopProcess(running, graceful = true)
        }
    }

    private fun stopProcess(target: Process, graceful: Boolean) {
        runCatching { target.outputStream.close() }
        if (graceful && target.isAlive) {
            val deadline = System.currentTimeMillis() + 2000
            while (target.isAlive && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(50)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        if (target.isAlive) {
            runCatching { target.destroyForcibly() }
        }
    }

    /**
     * Watches a running helper; an unexpected exit clears the cached reference, logs it and reports
     * the exit code/output tail so the service can fail instead of staying Connected with no data path.
     * An intentional stop clears [process] and [onUnexpectedExit] first, so it is not reported.
     */
    private fun startSupervisor(target: Process, reader: Thread, output: ArrayList<String>) {
        Thread {
            val exitCode = runCatching { target.waitFor() }.getOrNull()
            // Let the log reader drain the remaining lines before reading the tail.
            runCatching { reader.join(500) }
            var callback: ((String) -> Unit)? = null
            var tail = ""
            synchronized(lock) {
                if (process === target) {
                    process = null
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

    private fun writeConfigFile(file: File, content: String) {
        FileOutputStream(file).use { stream ->
            stream.write(content.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }.onFailure { Logs.w("root-ebpf config permissions: ${it.readableMessage}") }
    }
}
