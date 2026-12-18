package io.nekohasekai.sagernet.bg

import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.database.SettingsRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceLifecyclePolicyTest {

    @Test
    fun explicitStartAlwaysRuns() {
        assertTrue(ServiceLifecyclePolicy.shouldStartOnCommand(false, false, false))
    }

    @Test
    fun stickyRestartRequiresDesiredOrAlwaysOn() {
        assertTrue(ServiceLifecyclePolicy.shouldStartOnCommand(true, true, false))
        assertFalse(ServiceLifecyclePolicy.shouldStartOnCommand(true, false, false))
        assertTrue(ServiceLifecyclePolicy.shouldStartOnCommand(true, false, true))
    }

    @Test
    fun stopsKeepDesiredRunningOnlyWhenRestarting() {
        assertTrue(ServiceLifecyclePolicy.shouldKeepDesiredRunning(startInPlace = true, finishRestart = false))
        assertTrue(ServiceLifecyclePolicy.shouldKeepDesiredRunning(startInPlace = false, finishRestart = true))
        assertFalse(ServiceLifecyclePolicy.shouldKeepDesiredRunning(startInPlace = false, finishRestart = false))
    }

    @Test
    fun desiredRunningStateIsDeviceLocal() {
        assertTrue(SettingsRegistry.ANDROID_KEYS.contains(Key.SERVICE_DESIRED_RUNNING))
        assertTrue(SettingsRegistry.DEVICE_LOCAL_KEYS.contains(Key.SERVICE_DESIRED_RUNNING))
    }
}
