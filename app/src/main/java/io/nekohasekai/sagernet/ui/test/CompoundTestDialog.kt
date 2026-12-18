package io.nekohasekai.sagernet.ui.test

import io.nekohasekai.sagernet.bg.test.TestSpec

/** The compound test's steps (TestRunner::CompoundPlan); [removeUnavailable] is only set with [url]. */
data class CompoundPlan(
    val url: Boolean,
    val removeUnavailable: Boolean,
    val services: Boolean,
    val serviceIds: List<String>,
) {
    fun applyTo(spec: TestSpec): TestSpec = spec.copy(
        kind = TestSpec.KIND_COMPOUND,
        compoundUrl = url,
        compoundRemoveUnavailable = removeUnavailable,
        compoundServices = services,
        compoundServiceIds = serviceIds,
    )
}
