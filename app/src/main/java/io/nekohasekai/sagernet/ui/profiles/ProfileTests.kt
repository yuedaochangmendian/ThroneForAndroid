package io.nekohasekai.sagernet.ui.profiles

import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher

/**
 * Test-column bookkeeping shared with the COUI profiles screen: starting a test turns on the matching result column
 * of the group (the old View test entry points moved to the Compose shell).
 */
internal object ProfileTests {

    /**
     * testPanelSeeded (mainwindow_view.cpp): a test that starts turns on the rows' results of its kind in group
     * [groupId], latency or exit IP; a service check has its own line instead of a column bit.
     */
    internal fun showTestedColumn(kind: Int, groupId: Long) {
        if (groupId <= 0L) return
        val bit = when (kind) {
            TestSpec.KIND_URL -> ProxyGroup.VisibleColumns.LATENCY
            TestSpec.KIND_IP -> ProxyGroup.VisibleColumns.EXIT_IP
            // Service results have their own line, shown by show_services rather than a column bit.
            else -> return
        }
        runOnDefaultDispatcher {
            var shown = false
            val group = GroupFields.update(groupId) {
                if (it.visibleColumns and bit == 0) {
                    it.updateVisibleColumns(it.visibleColumns or bit)
                    shown = true
                }
            }
            if (shown && group != null) GroupRepo.postUpdate(group)
        }
    }
}
