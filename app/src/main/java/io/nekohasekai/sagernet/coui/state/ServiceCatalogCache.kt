package io.nekohasekai.sagernet.coui.state

import io.nekohasekai.sagernet.bg.test.ServiceCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * In-memory cache of [ServiceCatalog.saved]: the catalogue file is read and parsed once off the main thread
 * instead of on every composition or dialog open. Call [load] from a coroutine; [cached] is the last result.
 */
object ServiceCatalogCache {

    @Volatile
    private var cached: ServiceCatalog? = null

    @Volatile
    private var loaded = false

    fun cached(): ServiceCatalog? = cached

    suspend fun load(force: Boolean = false): ServiceCatalog? {
        if (!force && loaded) return cached
        val value = withContext(Dispatchers.IO) {
            runCatching { ServiceCatalog.saved() }.getOrNull()
        }
        cached = value
        loaded = true
        return value
    }
}
