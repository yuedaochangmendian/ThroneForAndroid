package io.nekohasekai.sagernet.bg.proto

import io.nekohasekai.sagernet.bg.CoreRuntime
import io.nekohasekai.sagernet.bg.test.TestTags
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.completeWith
import io.throneproj.mobile.Instance
import io.throneproj.mobile.Mobile
import io.throneproj.mobile.TestRequest
import io.throneproj.mobile.URLTestHandler
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The URL test through the running instance's `proxy` outbound (the stats bar's ISagerNetService.urlTest). A failure
 * the core marks inconclusive (the default interface was gone or replaced while it ran) is
 * [ProxyEntity.LATENCY_INCONCLUSIVE] (url_test_current, mainwindow_view.cpp:405-433). [vpnExit] is kept for callers
 * but no longer produces a connect-only verdict.
 */
suspend fun urlTestCurrent(instance: Instance, core: CoreConfig, url: String, timeoutMs: Int, vpnExit: Boolean): Int {
    val request = TestRequest().apply {
        testCurrent = true
        this.url = url
        this.timeoutMs = timeoutMs
        maxConcurrency = 1
        core.outboundTags.forEach(::addOutboundTag)
    }
    val latency = AtomicInteger(-1)
    val failure = AtomicReference<String?>(null)
    val networkDown = AtomicBoolean(false)
    TestTags.holding(listOf(TestTags.ofCurrent(core.coreConfig), TestTags.CURRENT)) {
        suspendCancellableCoroutine<Unit> { continuation ->
            Mobile.startURLTest(instance, CoreRuntime.platform, request, object : URLTestHandler {
                override fun onResult(tag: String?, latencyMs: Int, error: String?, inconclusive: Boolean) {
                    if (error.isNullOrEmpty()) {
                        latency.set(latencyMs)
                    } else {
                        failure.set(error)
                        networkDown.set(inconclusive)
                    }
                }

                override fun onDone() {
                    continuation.completeWith(Result.success(Unit))
                }
            })
        }
    }
    val error = failure.get()
    if (error != null && !ProxyEntity.isTestAborted(error)) {
        if (networkDown.get()) {
            Logs.w("URL test error: $error")
            return ProxyEntity.LATENCY_INCONCLUSIVE
        }
    }
    val result = latency.get()
    if (error != null || result < 0) throw IllegalStateException(error ?: "url test produced no result")
    return result
}

/**
 * vpn_exit_endpoint (mainwindow_view.cpp:360-371): no VPN-endpoint protocols remain, so no profile exits through a
 * tunnel of its own; kept as a constant for the callers in BaseService and ExitIp.
 */
internal fun exitsThroughVpn(profile: ProxyEntity?): Boolean = false

/** What a probe box is started with: the config and the tags to measure. */
internal fun CoreConfig.applyTo(request: TestRequest) {
    request.coreConfig = coreConfig
    outboundTags.forEach(request::addOutboundTag)
}
