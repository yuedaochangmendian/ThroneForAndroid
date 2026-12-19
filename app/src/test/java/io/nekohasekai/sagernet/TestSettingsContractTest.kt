package io.nekohasekai.sagernet

import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.ktx.PreferenceProxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestSettingsContractTest {

    @Test
    fun freshInstallDefaultsMatchThroneBaseline() {
        assertEquals("https://cp.cloudflare.com/", SettingsRegistry.TEST_URL.default)
        assertEquals(5, SettingsRegistry.TEST_CONCURRENT.default)
        assertEquals(10000, SettingsRegistry.URL_TEST_TIMEOUT_MS.default)
        assertEquals(SpeedTestSettings.FULL, SettingsRegistry.SPEED_TEST_MODE.default)
        assertEquals(5000, SettingsRegistry.SPEED_TEST_TIMEOUT_MS.default)
        assertEquals("http://cachefly.cachefly.net/5mb.test", SettingsRegistry.SIMPLE_DL_URL.default)
    }

    @Test
    fun stockTestDefaultsAndMigrationListsMatchRegistry() {
        assertEquals("https://cp.cloudflare.com/", SettingsRegistry.TEST_URL.encodedDefault)
        assertEquals("5", SettingsRegistry.TEST_CONCURRENT.encodedDefault)
        assertEquals("10000", SettingsRegistry.URL_TEST_TIMEOUT_MS.encodedDefault)
        assertEquals("http://cachefly.cachefly.net/5mb.test", SettingsRegistry.SIMPLE_DL_URL.encodedDefault)
        assertEquals("http://cachefly.cachefly.net/1mb.test", SettingsRegistry.OLD_SIMPLE_DL_URL)
        assertTrue(SettingsRegistry.OLD_TEST_URLS.contains("http://www.gstatic.com/generate_204"))
        assertTrue(SettingsRegistry.OLD_TEST_URLS.contains("https://www.gstatic.com/generate_204"))
        assertTrue(SettingsRegistry.OLD_TEST_URLS.contains("http://cp.cloudflare.com/"))
        assertFalse(SettingsRegistry.OLD_TEST_URLS.contains("https://cp.cloudflare.com/"))
    }

    @Test
    fun bypassModeKeepsItsOldDefaultOnlyForInstallsThatReliedOnIt() {
        // Apps VPN mode was on and the bypass switch was never touched: the old default is written once.
        assertEquals("true", SettingsRegistry.migratedBypassMode { key -> if (key == Key.PROXY_APPS) "true" else null })
        // A fresh install, or one that never enabled the mode, takes the new default.
        assertEquals(null, SettingsRegistry.migratedBypassMode { null })
        assertEquals(null, SettingsRegistry.migratedBypassMode { key -> if (key == Key.PROXY_APPS) "false" else null })
        // A stored value, whatever it is, stays.
        assertEquals(null, SettingsRegistry.migratedBypassMode { key -> if (key == Key.BYPASS_MODE) "false" else "true" })
    }

    @Test
    fun preferenceProxyPrefersStoredValuesOverDefaults() {
        val values = mutableMapOf<String, Any>(
            SettingsRegistry.TEST_URL.key to "https://example.com/custom-latency",
            SettingsRegistry.TEST_CONCURRENT.key to 3,
        )
        val url = proxy(values, SettingsRegistry.TEST_URL.key, SettingsRegistry.TEST_URL.default)
        val concurrent = proxy(values, SettingsRegistry.TEST_CONCURRENT.key, SettingsRegistry.TEST_CONCURRENT.default)

        assertEquals("https://example.com/custom-latency", url.getter(url.name, url.defaultValue()))
        assertEquals(3, concurrent.getter(concurrent.name, concurrent.defaultValue()))

        values[SettingsRegistry.TEST_URL.key] = "https://example.com/other-latency"
        values[SettingsRegistry.TEST_CONCURRENT.key] = 7
        assertEquals("https://example.com/other-latency", url.getter(url.name, url.defaultValue()))
        assertEquals(7, concurrent.getter(concurrent.name, concurrent.defaultValue()))
    }

    @Test
    fun desktopBackupOnlyAcceptsValidTestValues() {
        assertFalse(SettingsRegistry.SPEED_TEST_MODE.accepts("invalid"))
        assertFalse(SettingsRegistry.SPEED_TEST_MODE.accepts("5"))
        assertTrue(SettingsRegistry.SPEED_TEST_MODE.accepts(SpeedTestSettings.SIMPLE_DOWNLOAD.toString()))
        // The removed "Only country" mode reads as the default, download + upload.
        assertFalse(SettingsRegistry.SPEED_TEST_MODE.accepts("4"))
        assertFalse(SettingsRegistry.SPEED_TEST_TIMEOUT_MS.accepts("0"))
        assertTrue(SettingsRegistry.SPEED_TEST_TIMEOUT_MS.accepts("5000"))
        assertFalse(SettingsRegistry.SIMPLE_DL_URL.accepts("file:///tmp/test.bin"))
        assertTrue(SettingsRegistry.SIMPLE_DL_URL.accepts("https://example.com/imported.bin"))

        assertEquals(SpeedTestSettings.MODE_SIMPLE_DOWNLOAD, SpeedTestSettings.modeName(SpeedTestSettings.SIMPLE_DOWNLOAD))
        assertEquals(SpeedTestSettings.MODE_DOWNLOAD_UPLOAD, SpeedTestSettings.modeName(4))
        assertEquals(SpeedTestSettings.MODE_DOWNLOAD_UPLOAD, SpeedTestSettings.modeName(42))
    }

    @Test
    fun urlTimeoutAndMuxZeroValuesMatchEditors() {
        // The URL-test dialog stores 0 as the default; the mux rows default to 0 and allow it.
        assertTrue(SettingsRegistry.URL_TEST_TIMEOUT_MS.accepts("0"))
        assertFalse(SettingsRegistry.URL_TEST_TIMEOUT_MS.accepts("-1"))
        assertTrue(SettingsRegistry.MUX_CONCURRENCY.accepts("0"))
        assertTrue(SettingsRegistry.MUX_MAX_CONNECTIONS.accepts("0"))
        assertTrue(SettingsRegistry.MUX_BRUTAL_UP_MBPS.accepts("0"))
        assertTrue(SettingsRegistry.MUX_BRUTAL_DOWN_MBPS.accepts("0"))
    }

    private fun <T : Any> proxy(
        values: MutableMap<String, Any>,
        key: String,
        default: T,
    ) = PreferenceProxy(
        name = key,
        defaultValue = { default },
        getter = { name, fallback -> values[name] as? T ?: fallback },
        setter = { name, value -> values[name] = value },
    )
}
