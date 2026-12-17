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

    fun startEbpfHelper(onUnexpectedExit: ((String) -> Unit)? = null) {
        synchronized(lock) {
            stopLocked()
            val su = RootShell.requireRootSu()
            val config = RootEbpfConfig.build()
            val dir = File(app.filesDir, "root").apply { mkdirs() }
            val configFile = File(dir, "ebpf.json")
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
                val started = ProcessBuilder(su, "-c", command)
                    .redirectErrorStream(true)
                    .start()
                val ready = CountDownLatch(1)
                val readySeen = AtomicBoolean(false)
                val output = ArrayList<String>()
                val reader = Thread {
                    try {
                        started.inputStream.bufferedReader().useLines { lines ->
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
                    start()
                }
                val ok = try {
                    ready.await(30, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    false
                }
                if (!ok || !readySeen.get() || !started.isAlive) {
                    // Give the reader a brief moment to flush the failure reason.
                    reader.join(500)
                    val tail = synchronized(output) { output.takeLast(8).joinToString(" | ") }
                    watchdogDestroy(started, 0)
                    throw IllegalStateException(
                        if (tail.isNotEmpty()) "eBPF root helper 启动失败: $tail"
                        else "eBPF root helper 启动失败：请确认已授予 root 且内核支持 eBPF/cgroup v2"
                    )
                }
                process = started
                this.onUnexpectedExit = onUnexpectedExit
                startSupervisorLocked(started, reader, output, onUnexpectedExit)
            } finally {
                // The Go helper unlinks the config right after reading it; once ready (or on any
                // failure path) remove it here too so mixed inbound credentials never linger.
                runCatching { configFile.delete() }
            }
        }
    }

    fun stopEbpfHelper() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        onUnexpectedExit = null
        val current = process ?: return
        process = null
        runCatching { current.outputStream.close() }
        val deadline = System.currentTimeMillis() + 2000
        while (current.isAlive && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                break
            }
        }
        if (current.isAlive) watchdogDestroy(current, 0)
    }

    /**
     * Watches a running helper; an unexpected exit clears the cached reference, logs it and reports
     * the exit code/output tail so the service can fail instead of staying Connected with no data path.
     * An intentional stop clears [process] and [onUnexpectedExit] first, so it is not reported.
     */
    private fun startSupervisorLocked(
        target: Process,
        reader: Thread,
        output: ArrayList<String>,
        onExit: ((String) -> Unit)?,
    ) {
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

    private fun watchdogDestroy(target: Process, delayMs: Long) {
        runCatching { target.outputStream.close() }
        runCatching { target.destroyForcibly() }
        if (delayMs <= 0) return
        Thread {
            try {
                Thread.sleep(delayMs)
                if (target.isAlive) target.destroyForcibly()
            } catch (_: Throwable) {
            }
        }.apply {
            isDaemon = true
            start()
        }
    }
}
