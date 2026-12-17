package io.nekohasekai.sagernet.coui.state

import android.content.Intent
import android.os.RemoteException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.preference.PreferenceDataStore
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.aidl.ISagerNetService
import io.nekohasekai.sagernet.aidl.LiveStatsBatch
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.aidl.TrafficData
import io.nekohasekai.sagernet.aidl.TrafficDataBatch
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.SagerConnection
import io.nekohasekai.sagernet.coui.ui.SubscriptionQueueStore
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupRepo
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.RouteManager
import io.nekohasekai.sagernet.database.SettingsRegistry
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.SagerNet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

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
        // noTraffic posts announce a selection change (the View ProfileListAdapter ignores them for data):
        // bumping dataVersion here unmounts and resets the profile lists on every node tap.
        override suspend fun onUpdated(profile: ProxyEntity, noTraffic: Boolean) {
            if (noTraffic) bumpSelection() else bump()
        }
        override suspend fun onRemoved(groupId: Long, profileId: Long) = bump()
    }

    private fun bump() {
        _dataVersion.value = _dataVersion.value + 1
    }

    private fun bumpSelection() {
        _selectionVersion.value = _selectionVersion.value + 1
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

    data class RuleSetRefreshResult(val updated: Int, val error: String)

    /** Updates every remote rule-set of the running instance; [RuleSetRefreshResult.error] is empty on success. */
    suspend fun updateRuleSets(): RuleSetRefreshResult =
        withCoreService(RuleSetRefreshResult(0, "not connected")) { service ->
            val raw = runCatching { service.updateRuleSets() }.getOrElse {
                return@withCoreService RuleSetRefreshResult(0, it.readableMessage)
            }
            val root = JsonInput.parseObjectOrNull(raw)
                ?: return@withCoreService RuleSetRefreshResult(0, "invalid response")
            RuleSetRefreshResult(root.int("updated"), root.string("error"))
        }

    /**
     * Resets the running core's traffic counters and stored rows for [profileIds] through :bg.
     * Returns null when :bg is not connected (the caller clears ProfileManager itself), "" on
     * success, or an error message. Blocking binder call, run on IO.
     */
    suspend fun resetTraffic(profileIds: LongArray): String? = withContext(Dispatchers.IO) {
        val service = connection.service ?: return@withContext null
        try {
            service.resetTraffic(profileIds).orEmpty()
        } catch (e: Exception) {
            Logs.w(e)
            e.readableMessage
        }
    }

    /** Asks the running service to reset its outbound connections (the service itself toasts the result). */
    fun resetConnections() {
        app.sendBroadcast(Intent(Action.RESET_UPSTREAM_CONNECTIONS).setPackage(app.packageName))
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

    /** Rebinds after a service class change (VPN <-> proxy / root eBPF) so callbacks follow the new component. */
    fun rebind() {
        if (!connected) return
        connection.disconnect(app)
        connection.connect(app, this)
    }

    override fun cbSpeedUpdate(stats: SpeedDisplayData) {
        _speed.value = stats
    }

    override suspend fun cbTrafficUpdate(data: TrafficDataBatch) {
        ProfileManager.postUpdate(data.items)
    }

    /**
     * The :bg service switched the profile (a notification/tile/shortcut switch): mirror its selection in this
     * process so the profile pages and notification host pick it up without waiting for a restart.
     */
    override fun cbSelectorUpdate(id: Long) {
        val old = DataStore.selectedProxy
        DataStore.selectedProxy = id
        DataStore.currentProfile = id
        _selectionVersion.value = _selectionVersion.value + 1
        runOnDefaultDispatcher {
            ProfileManager.postUpdate(old, true)
            ProfileManager.postUpdate(id, true)
        }
    }

    // ------------------------------------------------------------------------------------------------ outbound groups / Clash API

    data class CoreOutboundItem(
        val tag: String,
        val type: String,
        val urlTestTime: Long,
        val urlTestDelay: Int,
    )

    data class CoreOutboundGroup(
        val tag: String,
        val type: String,
        val selectable: Boolean,
        val selected: String,
        val isExpand: Boolean,
        val items: List<CoreOutboundItem>,
    )

    data class CoreGroupsResult(val groups: List<CoreOutboundGroup>, val error: String)

    data class ClashModeState(val mode: String, val modes: List<String>, val error: String)

    private suspend fun <T> withCoreService(default: T, block: (ISagerNetService) -> T): T =
        withContext(Dispatchers.IO) {
            val service = connection.service ?: return@withContext default
            try {
                block(service)
            } catch (e: Exception) {
                Logs.w(e)
                default
            }
        }

    suspend fun outboundGroups(): CoreGroupsResult = withCoreService(CoreGroupsResult(emptyList(), "not connected")) { service ->
        val root = JsonInput.parseObjectOrNull(runCatching { service.outboundGroups() }.getOrElse { return@withCoreService CoreGroupsResult(emptyList(), it.readableMessage) })
            ?: return@withCoreService CoreGroupsResult(emptyList(), "invalid response")
        val groups = root.array("groups").mapNotNull { value ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            CoreOutboundGroup(
                tag = obj.string("tag"),
                type = obj.string("type"),
                selectable = obj.bool("selectable"),
                selected = obj.string("selected"),
                isExpand = obj.bool("is_expand"),
                items = obj.array("items").mapNotNull { itemValue ->
                    val item = itemValue as? JsonObject ?: return@mapNotNull null
                    CoreOutboundItem(
                        tag = item.string("tag"),
                        type = item.string("type"),
                        urlTestTime = item.integer("url_test_time"),
                        urlTestDelay = item.int("url_test_delay"),
                    )
                },
            )
        }
        CoreGroupsResult(groups, root.string("error"))
    }

    suspend fun selectCoreOutbound(groupTag: String, outboundTag: String): String =
        withCoreService("not connected") { service -> service.selectOutbound(groupTag, outboundTag).orEmpty() }

    suspend fun urlTestCoreGroup(groupTag: String): String =
        withCoreService("not connected") { service -> service.urlTestGroup(groupTag).orEmpty() }

    suspend fun clashModeState(): ClashModeState =
        withCoreService(ClashModeState("", emptyList(), "not connected")) { service ->
            val root = JsonInput.parseObjectOrNull(service.clashModeState())
                ?: return@withCoreService ClashModeState("", emptyList(), "invalid response")
            ClashModeState(
                mode = root.string("mode"),
                modes = root.array("modes").strings(),
                error = root.string("error"),
            )
        }

    suspend fun setCoreClashMode(mode: String): String =
        withCoreService("not connected") { service -> service.setClashMode(mode).orEmpty() }

    /** Bytes of [tag] since the previous read; direction is "uplink" or "downlink". */
    suspend fun coreOutboundStats(tag: String, direction: String): Long =
        withCoreService(0L) { service -> service.queryOutboundStats(tag, direction) }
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
