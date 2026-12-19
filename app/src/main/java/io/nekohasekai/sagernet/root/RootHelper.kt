package io.nekohasekai.sagernet.root

import android.annotation.SuppressLint
import io.throneproj.mobile.Mobile
import kotlin.system.exitProcess

/**
 * Process entry point for the uid 0 helper started by `app_process`:
 *   CLASSPATH=<base.apk> /system/bin/app_process /system/bin \
 *       io.nekohasekai.sagernet.root.RootHelper <libthrone.so> <mode> <arg>
 */
object RootHelper {
    @JvmStatic
    @SuppressLint("UnsafeDynamicallyLoadedCode") // app_process helper loads the APK's own libthrone.so by path
    fun main(args: Array<String>) {
        if (args.size < 3) {
            System.err.println("usage: RootHelper <libthrone.so> <auto_redirect|auto_redirect_cleanup|ebpf> <arg>")
            exitProcess(2)
        }
        try {
            System.load(args[0])
            Mobile.runRootHelper(args[1], args[2])
        } catch (error: Throwable) {
            System.err.println("root helper failed: ${error.message}")
            error.printStackTrace()
            exitProcess(1)
        }
    }
}
