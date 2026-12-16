package io.nekohasekai.sagernet.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemverTest {

    @Test
    fun parsesCouiReleaseAndPreviewVersions() {
        val release = Semver.parse("2.1.1-coui.19")
        val preview = Semver.parse("v2.1.1-coui.19-pre.12")
        assertNotNull(release)
        assertNotNull(preview)
        assertEquals(listOf(2L, 1L, 1L), release!!.core)
        assertEquals(listOf(2L, 1L, 1L), preview!!.core)
        assertFalse(release!!.isPrerelease)
        assertTrue(preview!!.isPrerelease)
    }

    @Test
    fun previewBuildNumbersCompareNumerically() {
        assertTrue(Semver.compare("2.1.1-coui.19-pre.12", "2.1.1-coui.19-pre.9")!! > 0)
        assertTrue(Semver.compare("2.1.1-coui.19-pre.9", "2.1.1-coui.19-pre.12")!! < 0)
        assertEquals(0, Semver.compare("2.1.1-coui.19-pre.12", "v2.1.1-coui.19-pre.12"))
    }

    @Test
    fun couiReleaseOutranksItsPreviewsButSortsBelowNextCoui() {
        assertTrue(Semver.compare("2.1.1-coui.19", "2.1.1-coui.19-pre.999")!! > 0)
        assertTrue(Semver.compare("2.1.1-coui.19-pre.999", "2.1.1-coui.19")!! < 0)
        assertTrue(Semver.compare("2.1.1-coui.20", "2.1.1-coui.19-pre.999")!! > 0)
        assertTrue(Semver.compare("2.1.1-coui.19-pre.999", "2.1.1-coui.20-pre.1")!! < 0)
    }

    @Test
    fun standardSemverOrderingIsUnchanged() {
        assertTrue(Semver.compare("2.1.1", "2.1.1-pre.12")!! > 0)
        assertTrue(Semver.compare("2.1.1-pre.12", "2.1.1-pre.3")!! > 0)
        assertTrue(Semver.compare("2.1.2", "2.1.1-coui.99")!! > 0)
        assertNull(Semver.parse("latest"))
    }

    @Test
    fun couiTrackSortsAbovePlainVersionOfSameCore() {
        assertTrue(Semver.compare("2.1.1-coui.19", "2.1.1")!! > 0)
        assertTrue(Semver.compare("2.1.1", "2.1.1-coui.19")!! < 0)
        assertTrue(Semver.compare("2.1.1-coui.19-pre.1", "2.1.1-pre.12")!! > 0)
        assertTrue(Semver.compare("2.1.1", "2.1.1-coui.19-pre.1")!! > 0)
        assertTrue(Semver.compare("2.1.1-coui.19", "2.1.1-coui.19-pre.1")!! > 0)
    }
}
