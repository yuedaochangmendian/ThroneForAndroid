package io.nekohasekai.sagernet.coui.state

import io.nekohasekai.sagernet.ui.test.ServiceResults

/**
 * True when :bg has described the service definitions and every service is turned off: a service check
 * would have nothing to run. An unknown catalogue (null) is left to :bg to refuse. Reads the catalogue
 * file on IO (cached), so call it from a coroutine.
 */
internal suspend fun noServiceChecksEnabled(): Boolean =
    ServiceCatalogCache.load()?.enabled(ServiceResults.disabled)?.isEmpty() == true
