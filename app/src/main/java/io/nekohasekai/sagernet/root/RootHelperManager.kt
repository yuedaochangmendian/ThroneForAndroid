package io.nekohasekai.sagernet.root

import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.readableMessage
import java.io.File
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

    fun startEbpfHelper() {
        synchronized(lock) {
            stopLocked()
            val su = RootShell.requireRootSu()
            val config = RootEbpfConfig.build()
            val dir = File(app.filesDir, "root").apply { mkdirs() }
            val configFile = File(dir, "ebpf.json")
            configFile.writeText(config)
            val lib = File(app.applicationInfo.nativeLibraryDir, "libthrone.so")
            if (!lib.exists()) {
                throw IllegalStateException("未找到内核库 ${lib.absolutePath}")
            }
            val command = "LD_LIBRARY_PATH=${RootShell.shellQuote(lib.parentFile?.absolutePath.orEmpty())}" +
                " CLASSPATH=${RootShell.shellQuote(app.applicationInfo.sourceDir)}" +
                " /system/bin/app_process /system/bin io.nekohasekai.sagernet.root.RootHelper" +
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
                runCatching { started.outputStream.close() }
                watchdogDestroy(started, 1000)
                throw IllegalStateException(
                    if (tail.isNotEmpty()) "eBPF root helper 启动失败: $tail"
                    else "eBPF root helper 启动失败：请确认已授予 root 且内核支持 eBPF/cgroup v2"
                )
            }
            process = started
        }
    }

    fun stopEbpfHelper() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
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

    private fun watchdogDestroy(target: Process, delayMs: Long) {
        runCatching {
            target.destroy()
        }
        if (delayMs <= 0) return
        Thread {
            try {
                Thread.sleep(delayMs)
                if (target.isAlive) target.destroy()
            } catch (_: Throwable) {
            }
        }.apply {
            isDaemon = true
            start()
        }
    }
}
