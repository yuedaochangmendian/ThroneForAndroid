package io.nekohasekai.sagernet.outbound.config

import io.nekohasekai.sagernet.outbound.BuildContext
import io.nekohasekai.sagernet.outbound.BuildResult
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChainBuilderTest {

    private class CountingOutbound : Outbound("direct") {
        var builds = 0
        override fun build(ctx: BuildContext): BuildResult {
            builds++
            return BuildResult(JsonObject().also { it["type"] = "direct" })
        }
    }

    @Test
    fun candidateCheckAndChainsReuseHopBuildResultWithoutMutatingTemplate() {
        val hop = CountingOutbound()
        val state = BuildState(forTest = true, ports = PortLease())
        val builder = ChainBuilder({ if (it == 1L) hop else null }, BuildContext.DEFAULT, state)

        assertEquals("", builder.candidateError(listOf(1L)))
        assertEquals(1, hop.builds)

        builder.buildOutboundChain(ChainRequest(listOf(1L), "proxy"))
        assertFalse(state.error, state.failed)
        builder.buildOutboundChain(ChainRequest(listOf(1L), "route"))
        assertFalse(state.error, state.failed)

        // The cached BuildResult was reused for the candidate check and both chains.
        assertEquals(1, hop.builds)
        assertEquals(2, state.outbounds.size)
        assertEquals("proxy-0", (state.outbounds[0] as JsonObject).string("tag"))
        assertEquals("route-0", (state.outbounds[1] as JsonObject).string("tag"))
        assertTrue(state.outbounds[0] is JsonObject)
    }
}
