package io.nekohasekai.sagernet.bg.proto

import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.ServiceNotification
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.ktx.Logs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class ProxyInstance(profile: ProxyEntity, var service: BaseService.Interface? = null) :
    BoxInstance(profile) {

    var displayProfileName = ServiceNotification.genTitle(profile)

    // for TrafficLooper
    @Volatile
    var looper: TrafficLooper? = null

    /** Outbound tag -> the profiles whose traffic it carries: the `proxy` exit accounts for the started profile. */
    val trafficMap: Map<String, List<ProxyEntity>>
        get() = mapOf(CoreConfig.TAG_PROXY to listOf(profile))

    override fun buildConfig() {
        super.buildConfig()
        Logs.d(config.coreConfig)
    }

    override fun launch() {
        super.launch() // start box
        // Set before launch returns, on the thread close runs on: a close right after the start always finds it.
        looper = service?.let { TrafficLooper(it.data, CoroutineScope(Dispatchers.Default)) }
        looper?.start()
    }

    override fun close() {
        var closeError: Throwable? = null
        // Stop the traffic looper before closing the box: its final collect() reads the core's stats,
        // and it must not poll a closing box concurrently.
        val currentLooper = looper
        looper = null
        try {
            runBlocking { currentLooper?.stop() }
        } catch (error: Throwable) {
            closeError = error
        }
        try {
            super.close()
        } catch (error: Throwable) {
            if (closeError == null) {
                closeError = error
            } else if (closeError !== error) {
                closeError?.addSuppressed(error)
            }
        }
        closeError?.let { throw it }
    }
}
