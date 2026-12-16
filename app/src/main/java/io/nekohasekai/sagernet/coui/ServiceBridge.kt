package io.nekohasekai.sagernet.coui

import android.content.Intent
import android.os.RemoteException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.preference.PreferenceDataStore
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.aidl.ISagerNetService
import io.nekohasekai.sagernet.aidl.LiveStatsBatch
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.aidl.TrafficData
import io.nekohasekai.sagernet.aidl.TrafficDataBatch
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.SagerConnection
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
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

    /**
     * Bumped when the selected profile / running profile / current group preference changes, including writes made
     * outside the database listeners (GroupRepo.setCurrent, DataStore.selectedProxy).
     */
    private val _selectionVersion = MutableStateFlow(0L)
    val selectionVersion: StateFlow<Long> = _selectionVersion

    private val selectionListener = object : OnPreferenceDataStoreChangeListener {
        override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
            if (key == Key.PROFILE_ID || key == Key.PROFILE_CURRENT ||
                key == SettingsRegistry.CURRENT_GROUP.key
            ) {
                _selectionVersion.value = _selectionVersion.value + 1
            }
        }
    }

    private val connection = SagerConnection(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_FOREGROUND, true)
    private var connected = false

    private val profileListener = object : ProfileManager.Listener {
        override suspend fun onAdd(profile: ProxyEntity) = bump()
        // Traffic totals are persisted every second by :bg; they must not invalidate every list in the app.
        // Test results are observed through TestSessionClient.state instead.
        override suspend fun onUpdated(data: List<TrafficData>) {}
        override suspend fun onUpdated(profile: ProxyEntity, noTraffic: Boolean) = bump()
        override suspend fun onRemoved(groupId: Long, profileId: Long) = bump()
    }

    private fun bump() {
        _dataVersion.value = _dataVersion.value + 1
    }

    fun install() {
        if (connected) return
        connected = true
        connection.connect(app, this)
        DataStore.configurationStore.registerChangeListener(selectionListener)
        ProfileManager.addListener(profileListener)
        GroupRepo.addListener(object : GroupRepo.Listener {
            override suspend fun groupAdd(group: ProxyGroup) = bump()
            override suspend fun groupUpdated(group: ProxyGroup) = bump()
            override suspend fun groupRemoved(groupId: Long) = bump()
            override suspend fun groupUpdated(groupId: Long) = bump()
            override suspend fun groupsReordered() = bump()
        })
        RouteManager.addListener { runOnDefaultDispatcher { bump() } }
        SubscriptionQueueStore.install()
    }

    fun toggle() {
        if (DataStore.serviceState.canStop) {
            SagerNet.stopService()
        } else {
            // VPN consent is handled by the activity (VpnRequestActivity.StartService); the bridge
            // only starts when consent is already granted or the mode is proxy.
            SagerNet.startService()
        }
    }

    /** The running core's live stats batch (AIDL to :bg), or null when not connected. */
    fun liveStats(session: Long, afterSerial: Long): LiveStatsBatch? = try {
        connection.service?.liveStats(session, afterSerial)
    } catch (_: Exception) { null }

    fun stop() = SagerNet.stopService()
    fun reload() = SagerNet.reloadService()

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

    override fun onServiceConnected(service: ISagerNetService) {
        val s = try {
            BaseService.State.values().getOrNull(service.state) ?: BaseService.State.Idle
        } catch (_: Exception) {
            BaseService.State.Idle
        }
        DataStore.serviceState = s
        _state.value = s
        _profileName.value = try { service.profileName } catch (_: Exception) { null }
    }

    override fun onServiceDisconnected() {
        DataStore.serviceState = BaseService.State.Idle
        _state.value = BaseService.State.Idle
        _profileName.value = null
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

/** The selection version: selected / running profile and current group changes, including preference writes. */
@Composable
fun rememberSelectionVersion(): Long {
    val version by ServiceBridge.selectionVersion.collectAsStateWithLifecycle()
    return version
}
