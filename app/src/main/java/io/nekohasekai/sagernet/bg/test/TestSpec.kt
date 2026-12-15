package io.nekohasekai.sagernet.bg.test

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * One test session request. Empty/zero/negative option fields are filled from the settings in :bg
 * (`test_url`, `url_test_timeout_ms`, `test_concurrent`). With [testCurrent] the running instance is measured and
 * [profileIds] is ignored. The `compound` fields are the steps of a [KIND_COMPOUND] session (TestRunner::CompoundPlan).
 */
@Parcelize
data class TestSpec(
    val kind: Int,
    val profileIds: LongArray = LongArray(0),
    val testCurrent: Boolean = false,
    val scopeLabel: String = "",
    val url: String = "",
    val timeoutMs: Int = 0,
    val concurrency: Int = 0,
    val compoundUrl: Boolean = false,
    val compoundRemoveUnavailable: Boolean = false,
    val compoundServices: Boolean = false,
    val compoundServiceIds: List<String> = emptyList(),
) : Parcelable {

    override fun equals(other: Any?): Boolean = this === other ||
        other is TestSpec && kind == other.kind && profileIds.contentEquals(other.profileIds) &&
        testCurrent == other.testCurrent && scopeLabel == other.scopeLabel && url == other.url &&
        timeoutMs == other.timeoutMs && concurrency == other.concurrency &&
        compoundUrl == other.compoundUrl && compoundRemoveUnavailable == other.compoundRemoveUnavailable &&
        compoundServices == other.compoundServices &&
        compoundServiceIds == other.compoundServiceIds

    override fun hashCode(): Int = 31 * kind + profileIds.contentHashCode()

    companion object {
        const val KIND_URL = 0
        const val KIND_IP = 1

        /** The service availability checks (runServiceChecks): never automatic, the menus ask first. */
        const val KIND_SERVICE = 2

        /**
         * runCompoundTests: URL test and service check in turn, each over the profiles the one before passed; the
         * session reports each step as its own kind.
         */
        const val KIND_COMPOUND = 3

        /** kMaxServiceCheckProfiles: every profile sends about 20 requests to third-party services. */
        const val SERVICE_MAX_PROFILES = 100

        /** Service checks of more profiles than this are confirmed first (mainwindow_setup.cpp startServiceChecks). */
        const val SERVICE_CONFIRM_ABOVE = 20
    }
}
