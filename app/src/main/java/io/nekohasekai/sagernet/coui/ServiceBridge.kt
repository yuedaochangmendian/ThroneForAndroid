package io.nekohasekai.sagernet.coui

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.aidl.TrafficDataBatch
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.SagerConnection
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The service state the Compose UI reads: one [SagerConnection] for the whole app (the old
 * MainActivity owned it), mirroring state / speed / traffic into flows. The :bg process keeps the
 * core; this only observes and sends the same broadcasts the View UI sent.
 */
object ServiceBridge : SagerConnection.Callback {

    private val _state = MutableStateFlow(DataStore.serviceState)
    val state: StateFlow<BaseService.State> = _state

    private val _profileName = MutableStateFlow<String?>(null)
    val profileName: StateFlow<String?> = _profileName

    private val _speed = MutableStateFlow(SpeedDisplayData())
    val speed: StateFlow<SpeedDisplayData> = _speed

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /** Bumped on every profile/group database change so lists re-read. */
    private val _dataVersion = MutableStateFlow(0L)
    val dataVersion: StateFlow<Long> = _dataVersion

    private val connection = SagerConnection(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_FOREGROUND, true)
    private var connected = false

    private val profileListener = object : ProfileManager.Listener {
        override suspend fun onAdd(profile: io.nekohasekai.sagernet.database.ProxyEntity) = bump()
        override suspend fun onUpdated(data: List<io.nekohasekai.sagernet.aidl.TrafficData>) = bump()
        override suspend fun onUpdated(profile: io.nekohasekai.sagernet.database.ProxyEntity, noTraffic: Boolean) = bump()
        override suspend fun onRemoved(groupId: Long, profileId: Long) = bump()
    }

    private fun bump() {
        _dataVersion.value = _dataVersion.value + 1
    }

    fun install() {
        if (connected) return
        connected = true
        connection.connect(app, this)
        ProfileManager.addListener(profileListener)
        io.nekohasekai.sagernet.database.GroupRepo.addListener(object : io.nekohasekai.sagernet.database.GroupRepo.Listener {
            override suspend fun groupAdd(group: io.nekohasekai.sagernet.database.ProxyGroup) = bump()
            override suspend fun groupUpdated(group: io.nekohasekai.sagernet.database.ProxyGroup) = bump()
            override suspend fun groupRemoved(groupId: Long) = bump()
            override suspend fun groupUpdated(groupId: Long) = bump()
            override suspend fun groupsReordered() = bump()
        })
        io.nekohasekai.sagernet.database.RouteManager.addListener { runOnDefaultDispatcher { bump() } }
    }

    fun toggle() {
        if (DataStore.serviceState.canStop) {
            io.nekohasekai.sagernet.SagerNet.stopService()
        } else {
            // VPN consent is handled by the activity (VpnRequestActivity.StartService); the bridge
            // only starts when consent is already granted or the mode is proxy.
            io.nekohasekai.sagernet.SagerNet.startService()
        }
    }

    /** The running core's live stats batch (AIDL to :bg), or null when not connected. */
    fun liveStats(session: Long, afterSerial: Long): io.nekohasekai.sagernet.aidl.LiveStatsBatch? = try {
        connection.service?.liveStats(session, afterSerial)
    } catch (_: Exception) { null }

    fun stop() = io.nekohasekai.sagernet.SagerNet.stopService()
    fun reload() = io.nekohasekai.sagernet.SagerNet.reloadService()

    fun switchProfile(profileId: Long) {
        val old = DataStore.selectedProxy
        DataStore.selectedProxy = profileId
        runOnDefaultDispatcher {
            ProfileManager.postUpdate(old, true)
            ProfileManager.postUpdate(profileId, true)
        }
        app.sendBroadcast(
            Intent(Action.SWITCH_PROFILE).setPackage(app.packageName).putExtra(Action.EXTRA_PROFILE_ID, profileId)
        )
    }

    override fun stateChanged(state: BaseService.State, profileName: String?, msg: String?) {
        DataStore.serviceState = state
        _state.value = state
        _profileName.value = profileName
        if (state == BaseService.State.Connecting) _error.value = null
        if (msg != null) _error.value = msg
    }

    override fun onServiceConnected(service: io.nekohasekai.sagernet.aidl.ISagerNetService) {
        val s = try {
            BaseService.State.values()[service.state]
        } catch (_: android.os.RemoteException) {
            BaseService.State.Idle
        }
        DataStore.serviceState = s
        _state.value = s
        _profileName.value = try { service.profileName } catch (_: android.os.RemoteException) { null }
    }

    override fun onServiceDisconnected() {
        DataStore.serviceState = BaseService.State.Idle
        _state.value = BaseService.State.Idle
    }

    override fun onBinderDied() {
        connection.disconnect(app)
        connection.connect(app, this)
    }

    override fun cbSpeedUpdate(stats: SpeedDisplayData) {
        _speed.value = stats
    }

    override suspend fun cbTrafficUpdate(data: TrafficDataBatch) {
        ProfileManager.postUpdate(data.items)
    }
}

/** The service state as Compose state. */
@Composable
fun rememberServiceState(): BaseService.State {
    val state by ServiceBridge.state.collectAsStateWithLifecycle()
    return state
}

/** The live speed as Compose state. */
@Composable
fun rememberSpeed(): SpeedDisplayData {
    val speed by ServiceBridge.speed.collectAsStateWithLifecycle()
    return speed
}

/** The data version; read it in a list page so database changes re-read it. */
@Composable
fun rememberDataVersion(): Long {
    val version by ServiceBridge.dataVersion.collectAsStateWithLifecycle()
    return version
}
