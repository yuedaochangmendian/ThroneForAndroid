package io.nekohasekai.sagernet.bg

/**
 * Small, deterministic decisions for the connection service's sticky restart and desired-running state.
 * Kept free of Android types so the rules can be unit tested directly.
 */
internal object ServiceLifecyclePolicy {

    /**
     * Explicit starts (intent != null) always run. A system sticky restart delivers a null intent, so it only
     * reconnects when the user still wants the service running or the system always-on VPN started us.
     */
    fun shouldStartOnCommand(
        intentIsNull: Boolean,
        desiredRunning: Boolean,
        alwaysOnVpn: Boolean,
    ): Boolean = !intentIsNull || desiredRunning || alwaysOnVpn

    /** A stop that ends in a restart (including an in-place start) must keep the desired-running flag set. */
    fun shouldKeepDesiredRunning(startInPlace: Boolean, finishRestart: Boolean): Boolean =
        startInPlace || finishRestart
}
