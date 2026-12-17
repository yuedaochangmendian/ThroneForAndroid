package io.nekohasekai.sagernet.coui.state

import io.nekohasekai.sagernet.bg.test.ServiceCatalog
import io.nekohasekai.sagernet.ui.test.ServiceResults

/**
 * True when :bg has described the service definitions and every service is turned off: a service check
 * would have nothing to run. An unknown catalogue (null) is left to :bg to refuse.
 */
internal fun noServiceChecksEnabled(): Boolean =
    ServiceCatalog.saved()?.enabled(ServiceResults.disabled)?.isEmpty() == true
