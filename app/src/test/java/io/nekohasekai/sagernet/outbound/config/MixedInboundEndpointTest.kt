package io.nekohasekai.sagernet.outbound.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MixedInboundEndpointTest {

    @Test
    fun wildcardAndLoopbackListenAddressesMapToLoopback() {
        assertEquals("127.0.0.1", MixedInboundEndpoint.clientHost(""))
        assertEquals("127.0.0.1", MixedInboundEndpoint.clientHost("0.0.0.0"))
        assertEquals("127.0.0.1", MixedInboundEndpoint.clientHost("::"))
        assertEquals("127.0.0.1", MixedInboundEndpoint.clientHost("[::]"))
        assertEquals("127.0.0.1", MixedInboundEndpoint.clientHost("localhost"))
        assertEquals("127.0.0.1", MixedInboundEndpoint.clientHost("127.0.0.1"))
    }

    @Test
    fun concreteLanAndIpv6AddressesAreKept() {
        assertEquals("192.168.1.5", MixedInboundEndpoint.clientHost("192.168.1.5"))
        assertEquals("2001:db8::1", MixedInboundEndpoint.clientHost("[2001:db8::1]"))
    }

    @Test
    fun loopbackHostDetectionMatchesClientHostRules() {
        assertTrue(MixedInboundEndpoint.isLoopbackHost("127.0.0.2"))
        assertTrue(MixedInboundEndpoint.isLoopbackHost("::1"))
        assertTrue(MixedInboundEndpoint.isLoopbackHost("localhost"))
        assertFalse(MixedInboundEndpoint.isLoopbackHost("192.168.1.5"))
    }
}
