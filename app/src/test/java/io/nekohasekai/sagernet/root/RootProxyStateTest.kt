package io.nekohasekai.sagernet.root

import org.junit.Assert.assertEquals
import org.junit.Test

class RootProxyStateTest {

    @Test
    fun normalizeTreatsNullAndZeroAsUnset() {
        assertEquals("", RootProxyState.normalize(null))
        assertEquals("", RootProxyState.normalize("null"))
        assertEquals("", RootProxyState.normalize(":0"))
        assertEquals("", RootProxyState.normalize("  "))
        assertEquals("127.0.0.1:2080", RootProxyState.normalize(" 127.0.0.1:2080 "))
    }

    @Test
    fun formatBracketsIpv6Hosts() {
        assertEquals("127.0.0.1:2080", RootProxyState.formatProxyValue("127.0.0.1", 2080))
        assertEquals("[2001:db8::1]:2080", RootProxyState.formatProxyValue("2001:db8::1", 2080))
        assertEquals("[2001:db8::1]:2080", RootProxyState.formatProxyValue("[2001:db8::1]", 2080))
    }

    @Test
    fun restoreRestoresOurAppliedValue() {
        assertEquals(
            RootProxyState.RestoreAction.RESTORE,
            RootProxyState.restoreAction("127.0.0.1:2080", "127.0.0.1:2080", "proxy.lan:8080"),
        )
    }

    @Test
    fun restoreRestoresLegacyLeftoverValueAfterCrashBeforeLatestPut() {
        assertEquals(
            RootProxyState.RestoreAction.RESTORE,
            RootProxyState.restoreAction("127.0.0.1:2080", "127.0.0.1:2081", "proxy.lan:8080", "127.0.0.1:2080"),
        )
    }

    @Test
    fun restoreClearsWriteAheadStateWhenPutNeverLanded() {
        assertEquals(
            RootProxyState.RestoreAction.CLEAR_UNCHANGED,
            RootProxyState.restoreAction("proxy.lan:8080", "127.0.0.1:2080", "proxy.lan:8080"),
        )
        assertEquals(
            RootProxyState.RestoreAction.CLEAR_UNCHANGED,
            RootProxyState.restoreAction("", "127.0.0.1:2080", ""),
        )
    }

    @Test
    fun restoreLeavesExternalChangeUntouched() {
        assertEquals(
            RootProxyState.RestoreAction.LEAVE_EXTERNAL,
            RootProxyState.restoreAction("other.proxy:9999", "127.0.0.1:2080", "proxy.lan:8080"),
        )
    }

    @Test
    fun restoreLeavesExternalClearUntouchedWhenPreviousWasSet() {
        assertEquals(
            RootProxyState.RestoreAction.LEAVE_EXTERNAL,
            RootProxyState.restoreAction("", "127.0.0.1:2080", "proxy.lan:8080"),
        )
        assertEquals(
            RootProxyState.RestoreAction.CLEAR_UNCHANGED,
            RootProxyState.restoreAction("", "127.0.0.1:2080", ""),
        )
    }
}
