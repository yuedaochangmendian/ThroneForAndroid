package io.nekohasekai.sagernet.bg

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.*
import android.widget.Toast
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.BootReceiver
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.aidl.ISagerNetService
import io.nekohasekai.sagernet.aidl.ISagerNetServiceCallback
import io.nekohasekai.sagernet.aidl.LiveStatsBatch
import io.nekohasekai.sagernet.appwidget.Widgets
import io.nekohasekai.sagernet.bg.proto.DeferredRuleSets
import io.nekohasekai.sagernet.bg.proto.LocalDnsFailedException
import io.nekohasekai.sagernet.bg.proto.ProxyInstance
import io.nekohasekai.sagernet.bg.proto.RuleSetDownloadFailedException
import io.nekohasekai.sagernet.bg.proto.exitsThroughVpn
import io.nekohasekai.sagernet.bg.proto.urlTestCurrent
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProfileOrder
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.*
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.json.jsonObjectOf
import io.nekohasekai.sagernet.utils.DefaultNetworkListener
import io.nekohasekai.sagernet.utils.PlatformNotifications
import io.nekohasekai.sagernet.utils.WifiStateAccess
import io.throneproj.mobile.Instance
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.nekohasekai.sagernet.matsuri.Protocols
import io.nekohasekai.sagernet.matsuri.utils.Util
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class BaseService {

    companion object {
        /**
         * The main core's build, start and close: blocking JNI and database work kept off the main looper, one at a
         * time, so a close never overlaps a start.
         */
        internal val coreDispatcher = Executors.newSingleThreadExecutor { Thread(it, "CoreLifecycle") }.asCoroutineDispatcher()
    }

    enum class State(
        val canStop: Boolean = false,
        val started: Boolean = false,
        val connected: Boolean = false,
    ) {
        /**
         * Idle state is only used by UI and will never be returned by BaseService.
         */
        Idle, Connecting(true, true, false), Connected(true, true, true), Stopping, Stopped,
    }

    interface ExpectedException

    class Data internal constructor(private val service: Interface) {
        var state = State.Stopped
        var proxy: ProxyInstance? = null
        var notification: ServiceNotification? = null
        var wifiMonitor: WifiStateAccess.Monitor? = null

        // Pause and wake are JNI calls into the core: run them in order and off the main thread.
        private val idleLock = Mutex()

        @Volatile
        private var pausedBox: Instance? = null

        // after-start actions (Wi-Fi state, device idle, reset connections) that touch the box: cancelled on stop
        // and every box call goes through coreDispatcher so none can overlap killProcesses/close.
        private val actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val actionLock = Any()
        private val actionJobs = LinkedHashSet<Job>()

        val receiver = broadcastReceiver { ctx, intent ->
            // Stopped behind the kill switch, only the switch going off matters.
            if (state == State.Stopped && intent.action != Action.KILL_SWITCH_OFF) return@broadcastReceiver
            when (intent.action) {
                Intent.ACTION_SHUTDOWN -> service.persistStats()
                Action.RELOAD -> service.reload()
                Action.CLOSE -> {
                    // User-requested stop: persist before the async cleanup so a kill mid-stop cannot resurrect.
                    DataStore.serviceDesiredRunning = false
                    service.stopRunner()
                }
                Action.SWITCH_NEXT -> service.switchRelative(1)
                Action.SWITCH_PREVIOUS -> service.switchRelative(-1)
                Action.SWITCH_PROFILE -> service.switchProfile(intent.getLongExtra(Action.EXTRA_PROFILE_ID, 0L))
                Action.REFRESH_WIFI_STATE -> launchAction { refreshWifiState(ctx) }
                Action.REFRESH_NOTIFICATION -> refreshNotification()
                Action.KILL_SWITCH_OFF -> service.killSwitchOff()
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> launchAction { applyIdleMode() }

                Action.RESET_UPSTREAM_CONNECTIONS -> launchAction { resetUpstreamConnections(ctx) }
            }
        }

        private fun refreshNotification() {
            val shown = notification ?: return
            val running = proxy
            runOnMainDispatcher {
                var oldTitle: String? = null
                val newTitle = running?.let { p ->
                    oldTitle = p.displayProfileName
                    withContext(Dispatchers.IO) { ServiceNotification.genTitle(p.profile) }
                        .also { p.displayProfileName = it }
                }
                if (notification === shown) shown.reloadSettings(oldTitle, newTitle)
            }
        }

        /** Runs [block] once a start in progress is over, tracking the job so stop can cancel it. */
        private fun launchAction(block: suspend () -> Unit) {
            val job = actionScope.launch {
                connectingJob?.takeIf { it.isActive }?.join()
                if (state != State.Connected) return@launch
                block()
            }
            synchronized(actionLock) { actionJobs.add(job) }
            job.invokeOnCompletion { synchronized(actionLock) { actionJobs.remove(job) } }
        }

        /** Cancels queued after-start work when the service starts stopping. */
        internal fun cancelActions() {
            val pending = synchronized(actionLock) {
                val copy = actionJobs.toList()
                actionJobs.clear()
                copy
            }
            pending.forEach { it.cancel() }
        }

        /** Serialized reset requested by NativeInterface when the default network changes under a running box. */
        fun resetNetworkOnInterfaceChange() {
            launchAction {
                withContext(coreDispatcher) {
                    if (state != State.Connected) return@withContext
                    proxy?.boxOrNull?.resetNetwork()
                }
            }
        }

        var closeReceiverRegistered = false

        /** True while this instance is the service that owns the persisted desired-running state. */
        var ownsDesiredState = false

        val binder = Binder(this)
        var connectingJob: Job? = null

        /** A plain stop asked for while a restart was stopping the old core: the restart ends stopped instead. */
        var stopRequested = false

        /** A start asked for while stopping, the later of it and [stopRequested] winning: the stop ends in a start. */
        var startRequested = false

        fun changeState(s: State, msg: String? = null) {
            if (state == s && msg == null) return
            state = s
            DataStore.serviceState = s
            binder.stateChanged(s, msg)
            Widgets.push(service as Context)
        }

        /** Reads the idle mode when the job runs, so the last of several quick events always wins. */
        private suspend fun applyIdleMode() = withContext(coreDispatcher) {
            idleLock.withLock {
                if (state != State.Connected) return@withLock
                val box = proxy?.boxOrNull ?: return@withLock
                if (SagerNet.power.isDeviceIdleMode) {
                    if (pausedBox !== box) {
                        box.pause()
                        pausedBox = box
                    }
                } else if (pausedBox === box) {
                    pausedBox = null
                    box.wake()
                    if (DataStore.configurationStore.getBoolean(Key.WAKE_RESET_CONNECTIONS, true)) {
                        box.resetNetwork()
                    }
                }
            }
        }

        private suspend fun refreshWifiState(ctx: Context) {
            val needsWifi = withContext(coreDispatcher) {
                if (state != State.Connected) return@withContext false
                val box = proxy?.boxOrNull ?: return@withContext false
                if (!box.needWIFIState()) return@withContext false
                box.updateWIFIState()
                true
            }
            if (needsWifi && WifiStateAccess.status(ctx) == WifiStateAccess.Status.OK) {
                PlatformNotifications.cancelWifiRulesInactive(ctx)
            }
        }

        private suspend fun resetUpstreamConnections(ctx: Context) {
            withContext(coreDispatcher) {
                if (state == State.Connected) proxy?.boxOrNull?.resetNetwork()
            }
            Util.collapseStatusBar(ctx)
            Toast.makeText(ctx, R.string.reset_upstream_connections_done, Toast.LENGTH_SHORT).show()
        }
    }

    class Binder(private var data: Data? = null) : ISagerNetService.Stub(), CoroutineScope,
        AutoCloseable {
        /** Client binder -> connection id: a remote client's callback arrives as a new proxy object on every call. */
        private val callbackIds = ConcurrentHashMap<IBinder, Int>()

        private val callbacks = object : RemoteCallbackList<ISagerNetServiceCallback>() {
            override fun onCallbackDied(callback: ISagerNetServiceCallback?, cookie: Any?) {
                callback?.let { callbackIds.remove(it.asBinder()) }
            }
        }

        override val coroutineContext = Dispatchers.Main.immediate + Job()

        override fun getState(): Int = (data?.state ?: State.Idle).ordinal
        override fun getProfileName(): String = data?.proxy?.displayProfileName ?: "Idle"

        override fun registerCallback(cb: ISagerNetServiceCallback, id: Int) {
            if (id == SagerConnection.CONNECTION_ID_RESTART_BG) {
                Runtime.getRuntime().exit(0)
                return
            }
            val binder = cb.asBinder()
            synchronized(callbackIds) {
                if (callbackIds.put(binder, id) == null && !callbacks.register(cb)) callbackIds.remove(binder)
            }
        }

        private val broadcastMutex = Mutex()

        suspend fun broadcast(work: (ISagerNetServiceCallback) -> Unit) {
            broadcastMutex.withLock {
                val count = callbacks.beginBroadcast()
                try {
                    repeat(count) {
                        try {
                            work(callbacks.getBroadcastItem(it))
                        } catch (_: RemoteException) {
                        } catch (_: Exception) {
                        }
                    }
                } finally {
                    callbacks.finishBroadcast()
                }
            }
        }

        /** [work] for the callbacks registered with [id] only. */
        suspend fun broadcast(id: Int, work: (ISagerNetServiceCallback) -> Unit) =
            broadcast { if (callbackIds[it.asBinder()] == id) work(it) }

        fun hasCallback(id: Int): Boolean = callbackIds.containsValue(id)

        override fun unregisterCallback(cb: ISagerNetServiceCallback) {
            synchronized(callbackIds) {
                callbackIds.remove(cb.asBinder())
                callbacks.unregister(cb)
            }
        }

        override fun resetTraffic(profileIds: LongArray): String = try {
            val target = profileIds.filter { it > 0L }.toLongArray()
            if (target.isEmpty()) {
                ""
            } else {
                runBlocking {
                    val looper = data?.proxy?.looper
                    if (looper != null) {
                        // The looper clears live counters and the stored rows in one serialized step.
                        looper.resetTraffic(target)
                    } else {
                        ProfileManager.resetTraffic(target)
                    }
                }
                ""
            }
        } catch (e: Throwable) {
            Logs.w(e)
            e.readableMessage
        }

        override fun urlTest(): Int {
            val proxy = data?.proxy?.takeIf { it.isInitialized() } ?: error("core not started")
            try {
                return runBlocking {
                    urlTestCurrent(
                        proxy.box, proxy.core, DataStore.testUrl, DataStore.urlTestTimeoutMs,
                        exitsThroughVpn(proxy.profile),
                    )
                }
            } catch (e: Exception) {
                error(Protocols.genFriendlyMsg(e.readableMessage))
            }
        }

        /**
         * Instance.updateRuleSets (core/internal/rulesets UpdateAll): every remote rule-set of the running instance,
         * at most 5 at a time within 60 s. Arrives on a binder thread, so blocking that long is fine.
         */
        override fun updateRuleSets(): String = try {
            val box = data?.takeIf { it.state.connected }?.proxy?.boxOrNull
            if (box == null) {
                ruleSetUpdateJson(0, "not running")
            } else {
                val update = box.updateRuleSets()
                ruleSetUpdateJson(update.updated, update.error ?: "")
            }
        } catch (e: Throwable) {
            ruleSetUpdateJson(0, e.readableMessage)
        }

        private fun ruleSetUpdateJson(updated: Int, error: String): String =
            jsonObjectOf("updated" to updated, "error" to error).toCompact()

        override fun liveStats(session: Long, afterSerial: Long): LiveStatsBatch = LiveStatsRecorder.batch(session, afterSerial)

        private fun runningBox(): Instance? = data?.takeIf { it.state.connected }?.proxy?.boxOrNull

        override fun outboundGroups(): String {
            val box = runningBox()
                ?: return jsonObjectOf("groups" to JsonArray(), "error" to "not running").toCompact()
            return try {
                val groups = JsonArray()
                val iter = box.groups()
                while (iter.hasNext()) {
                    val group = iter.next() ?: continue
                    val items = JsonArray()
                    val itemIter = group.getItems()
                    while (itemIter.hasNext()) {
                        val item = itemIter.next() ?: continue
                        items.add(jsonObjectOf(
                            "tag" to item.getTag(),
                            "type" to item.getType(),
                            "url_test_time" to item.getURLTestTime(),
                            "url_test_delay" to item.getURLTestDelay().toInt(),
                        ))
                    }
                    groups.add(jsonObjectOf(
                        "tag" to group.getTag(),
                        "type" to group.getType(),
                        "selectable" to group.getSelectable(),
                        "selected" to group.getSelected(),
                        "is_expand" to group.getIsExpand(),
                        "items" to items,
                    ))
                }
                jsonObjectOf("groups" to groups, "error" to "").toCompact()
            } catch (e: Throwable) {
                jsonObjectOf("groups" to JsonArray(), "error" to e.readableMessage).toCompact()
            }
        }

        override fun selectOutbound(groupTag: String?, outboundTag: String?): String = try {
            val box = runningBox() ?: error("not running")
            box.selectOutbound(groupTag.orEmpty(), outboundTag.orEmpty())
            ""
        } catch (e: Throwable) {
            e.readableMessage
        }

        override fun urlTestGroup(groupTag: String?): String = try {
            val box = runningBox() ?: error("not running")
            box.urlTestGroup(groupTag.orEmpty())
            ""
        } catch (e: Throwable) {
            e.readableMessage
        }

        override fun clashModeState(): String {
            val box = runningBox()
                ?: return jsonObjectOf("mode" to "", "modes" to JsonArray(), "error" to "not running").toCompact()
            return try {
                val modes = JsonArray()
                val iter = box.clashModeList()
                while (iter.hasNext()) {
                    val mode = iter.next() ?: continue
                    modes.add(mode)
                }
                jsonObjectOf("mode" to box.clashMode().orEmpty(), "modes" to modes, "error" to "").toCompact()
            } catch (e: Throwable) {
                jsonObjectOf("mode" to "", "modes" to JsonArray(), "error" to e.readableMessage).toCompact()
            }
        }

        override fun setClashMode(mode: String?): String = try {
            val box = runningBox() ?: error("not running")
            box.setClashMode(mode.orEmpty())
            ""
        } catch (e: Throwable) {
            e.readableMessage
        }

        override fun queryOutboundStats(tag: String?, direction: String?): Long = try {
            runningBox()?.queryOutboundStats(tag.orEmpty(), direction.orEmpty()) ?: 0L
        } catch (e: Throwable) {
            0L
        }

        fun stateChanged(s: State, msg: String?) = launch {
            val profileName = profileName
            broadcast { it.stateChanged(s.ordinal, profileName, msg) }
        }

        override fun close() {
            callbacks.kill()
            callbackIds.clear()
            cancel()
            data = null
        }
    }

    interface Interface {
        val data: Data
        val tag: String
        fun createNotification(profileName: String): ServiceNotification

        fun onBind(intent: Intent): IBinder? =
            if (intent.action == Action.SERVICE) data.binder else null

        /** The kill switch's tunnel is up (VpnService). */
        val trafficBlocked: Boolean get() = false

        /** A stop now would leave the kill switch's tunnel up. */
        fun keepsBlock(): Boolean = false

        /** VpnService puts the kill switch's tunnel up for the start; any other service ends a hold of it. */
        fun killSwitchBeforeStart() {
            KillSwitch.holder?.endBlock()
        }

        /** The kill switch was turned off, in the settings or from the notification. */
        fun killSwitchOff() {
            DataStore.killSwitch = false
        }

        fun reload() {
            if (DataStore.selectedProxy == 0L) {
                stopRunner(false, (this as Context).getString(R.string.profile_empty))
                return
            }
            val s = data.state
            when {
                s == State.Stopped -> startRunner()
                s.canStop -> stopRunner(true)
                else -> Logs.w("Illegal state $s when invoking use")
            }
        }

        /** Runs [id] instead of the current profile, staying in the foreground; the running profile is left alone. */
        fun switchProfile(id: Long) {
            if (id <= 0L) return
            DataStore.selectedProxy = id
            val s = data.state
            if (s.canStop && data.proxy?.profile?.id == id) return
            runOnDefaultDispatcher {
                data.binder.broadcast { it.cbSelectorUpdate(id) }
            }
            // While stopping, a restart in flight starts whatever is selected once the old core is gone.
            if (s.canStop) stopRunner(true) else Widgets.push(this as Context)
        }

        /** The neighbour [step] away in the group of the selected profile, wrapping around. */
        fun switchRelative(step: Int) {
            val current = DataStore.selectedProxy.takeIf { it > 0L } ?: data.proxy?.profile?.id ?: return
            val target = ProfileOrder.neighbour(current, step) ?: return
            switchProfile(target.id)
        }

        suspend fun startProcesses() {
            data.proxy!!.launch()
        }

        fun startRunner() {
            this as Context
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(Intent(this, javaClass))
            else startService(Intent(this, javaClass))
        }

        suspend fun killProcesses(): Throwable? {
            val proxy = data.proxy
            val serviceId = Integer.toHexString(System.identityHashCode(data))
            val proxyId = proxy?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "none"
            var cleanupError: Throwable? = null
            fun recordCleanupFailure(stage: String, error: Throwable) {
                if (cleanupError == null) {
                    cleanupError = error
                } else if (cleanupError !== error) {
                    cleanupError?.addSuppressed(error)
                }
                Logs.w(
                    "ServiceLifecycleTrace serviceId=$serviceId proxyId=$proxyId " +
                        "profileId=${proxy?.profile?.id ?: -1L} stage=$stage failed " +
                        "type=${error.javaClass.name} message=${error.message}"
                )
            }
            Logs.i(
                "ServiceLifecycleTrace serviceId=$serviceId proxyId=$proxyId " +
                    "profileId=${proxy?.profile?.id ?: -1L} stage=kill begin"
            )
            try {
                // Root helper (eBPF) forwards through the mixed inbound and the global proxy points at it:
                // tear both down before the core closes, and restore the system HTTP proxy.
                withContext(Dispatchers.IO) { io.nekohasekai.sagernet.root.RootRuntime.onServiceStopping() }
            } catch (error: Throwable) {
                recordCleanupFailure("root-runtime-stop", error)
            }
            try {
                data.wifiMonitor?.stop()
            } catch (error: Throwable) {
                recordCleanupFailure("wifi-monitor-stop", error)
            } finally {
                data.wifiMonitor = null
            }

            try {
                if (proxy != null) withContext(coreDispatcher) { proxy.close() }
                Logs.i(
                    "ServiceLifecycleTrace serviceId=$serviceId proxyId=$proxyId " +
                        "profileId=${proxy?.profile?.id ?: -1L} stage=proxy-close success"
                )
            } catch (error: Throwable) {
                recordCleanupFailure("proxy-close", error)
            }

            try {
                DefaultNetworkListener.stop(this)
            } catch (error: Throwable) {
                recordCleanupFailure("network-listener-stop", error)
            }

            Logs.i(
                "ServiceLifecycleTrace serviceId=$serviceId proxyId=$proxyId " +
                    "profileId=${proxy?.profile?.id ?: -1L} stage=kill done " +
                    "hasCleanupError=${cleanupError != null}"
            )
            return cleanupError
        }

        /**
         * A restart keeps the service, its notification and the receiver: the new core starts in place, so a switch
         * from the notification or a widget never needs another foreground-service start from the background.
         */
        fun stopRunner(restart: Boolean = false, msg: String? = null) {
            val ownsDesiredState = data.ownsDesiredState
            // Only clear references owned by this instance: when switching between VPN and proxy/root
            // service classes an older stopping instance can overlap the new one and must not null
            // the new service's VpnService channel mid-start (which broke TUN with "no VpnService").
            if (DataStore.baseService === this) DataStore.baseService = null
            if (DataStore.vpnService === this) DataStore.vpnService = null

            val serviceId = Integer.toHexString(System.identityHashCode(data))
            val proxy = data.proxy
            val proxyId = proxy?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "none"
            val caller = Thread.currentThread().stackTrace.firstOrNull { frame ->
                frame.className != Thread::class.java.name && frame.methodName != "stopRunner"
            }?.let { frame -> "${frame.className}.${frame.methodName}:${frame.lineNumber}" }
                ?: "unknown"
            Logs.i(
                "ServiceStopTrace serviceId=$serviceId proxyId=$proxyId restart=$restart " +
                    "state=${data.state} profileId=${proxy?.profile?.id ?: -1L} " +
                    "hasMessage=${msg != null} caller=$caller"
            )
            // A non-restart stop is the user stopping or the start failing: revoke desired state immediately so a
            // process kill during cleanup cannot be recovered as a sticky restart. Only the current owner writes it;
            // an older instance overlapping a newer VPN/Proxy service must not clear the new service's state.
            if (!restart && ownsDesiredState && DataStore.baseService == null) {
                DataStore.serviceDesiredRunning = false
            }
            if (data.state == State.Stopping) {
                // the old core now closes off the main thread, so a Stop can arrive in the middle of a restart
                if (!restart) {
                    data.stopRequested = true
                    data.startRequested = false
                }
                Logs.i(
                    "ServiceStopTrace serviceId=$serviceId proxyId=$proxyId " +
                        "stage=ignored-already-stopping"
                )
                return
            }
            this as Service

            data.stopRequested = false
            data.startRequested = false
            data.changeState(State.Stopping)
            data.cancelActions()
            val originalMessage = msg

            runOnMainDispatcher {
                var cleanupError: Throwable? = null
                fun recordCleanupFailure(stage: String, error: Throwable) {
                    if (cleanupError == null) {
                        cleanupError = error
                    } else if (cleanupError !== error) {
                        cleanupError?.addSuppressed(error)
                    }
                    Logs.w(
                        "ServiceStopTrace serviceId=$serviceId proxyId=$proxyId " +
                            "stage=$stage failed type=${error.javaClass.name} " +
                            "message=${error.message}"
                    )
                }

                try {
                    data.connectingJob?.cancelAndJoin() // ensure stop connecting first
                } catch (error: Throwable) {
                    recordCleanupFailure("connecting-job-cancel", error)
                } finally {
                    data.connectingJob = null
                }

                // A start that already came in keeps the notification too, so it needs no second startForeground; so
                // does a stop behind the kill switch, whose service stays.
                val switching = restart || data.startRequested
                val keepNotification = (switching || keepsBlock()) && data.notification != null
                if (keepNotification) {
                    if (switching) try {
                        data.notification?.postNotificationTitle(getString(R.string.notification_switching))
                    } catch (error: Throwable) {
                        recordCleanupFailure("notification-title", error)
                    }
                } else {
                    try {
                        data.notification?.destroy()
                    } catch (error: Throwable) {
                        recordCleanupFailure("notification-destroy", error)
                    } finally {
                        data.notification = null
                    }
                }

                try {
                    killProcesses()?.let { recordCleanupFailure("process-cleanup", it) }
                } catch (error: Throwable) {
                    recordCleanupFailure("process-cleanup-boundary", error)
                }

                val stopInstead = restart && data.stopRequested
                val startInstead = data.startRequested
                data.stopRequested = false
                data.startRequested = false
                val finishRestart = restart && !stopInstead
                // A start asked for meanwhile runs in place: on the kept notification or on the one it put up itself.
                val startInPlace = startInstead || (finishRestart && data.notification != null)
                // Keep desired true on restart paths; only the instance that still owns the service may clear it.
                // Never rewrite true here: an explicit SagerNet.stopService() from another process must win.
                if (!ServiceLifecyclePolicy.shouldKeepDesiredRunning(startInPlace, finishRestart) &&
                    ownsDesiredState && DataStore.baseService == null
                ) {
                    DataStore.serviceDesiredRunning = false
                }
                if (!startInPlace && !finishRestart) data.ownsDesiredState = false

                // Behind the kill switch the notification and the receiver stay until the switch goes off.
                if (!startInPlace && !trafficBlocked) {
                    try {
                        data.notification?.destroy()
                    } catch (error: Throwable) {
                        recordCleanupFailure("notification-destroy", error)
                    } finally {
                        data.notification = null
                    }
                    try {
                        if (data.closeReceiverRegistered) {
                            unregisterReceiver(data.receiver)
                        }
                    } catch (error: Throwable) {
                        recordCleanupFailure("receiver-unregister", error)
                    } finally {
                        data.closeReceiverRegistered = false
                    }
                }
                if (!startInPlace) PlatformNotifications.cancelWifiRulesInactive(this@Interface)
                data.proxy = null

                cleanupError?.let { error ->
                    Logs.w(
                        "ServiceStopTrace serviceId=$serviceId proxyId=$proxyId " +
                            "stage=cleanup failed type=${error.javaClass.name} " +
                            "message=${error.message} suppressed=${error.suppressed.size} " +
                            "originalMessagePreserved=${originalMessage != null}"
                    )
                }

                try {
                    data.changeState(State.Stopped, originalMessage)
                } catch (error: Throwable) {
                    recordCleanupFailure("state-stopped", error)
                }
                Logs.i(
                    "ServiceStopTrace serviceId=$serviceId proxyId=$proxyId " +
                        "stage=stopped restart=$restart startInstead=$startInstead " +
                        "hasCleanupError=${cleanupError != null}"
                )
                if (!finishRestart) {
                    DeferredRuleSets.serviceStopped()
                }

                try {
                    when {
                        startInPlace -> startProxy()
                        finishRestart -> startRunner()
                        trafficBlocked -> holdBlocked()
                        else -> stopSelf() // stop the service if nothing has bound to it
                    }
                } catch (error: Throwable) {
                    recordCleanupFailure("service-finish", error)
                    if (startInPlace) {
                        failRunner("${getString(R.string.service_failed)} ${error.readableMessage}")
                    }
                }
            }
        }

        /** Stopped behind the kill switch: the service stays in the foreground, its notification says so. */
        private suspend fun holdBlocked() {
            val notification = data.notification ?: createNotification("").also { data.notification = it }
            notification.postBlocking()
        }

        /**
         * A start that failed: MainActivity keeps showing [message] until the next start, also on a later visit, and
         * offers the DNS settings with it when [dnsSettings], a start without the rule-sets when [ruleSets].
         */
        fun failRunner(message: String, dnsSettings: Boolean = false, ruleSets: Boolean = false) {
            if (data.state != State.Stopping) {
                DataStore.serviceError = message
                DataStore.serviceErrorDns = dnsSettings
                DataStore.serviceErrorRuleSets = ruleSets
            }
            stopRunner(false, message)
        }

        fun persistStats() {
            // TODO NEW save app stats?
        }

        // networks
        var upstreamInterfaceName: String?

        suspend fun preInit() {
            // Tracks the underlying network for VpnService.setUnderlyingNetworks only; the
            // "reset on network change" switch is applied by NativeInterface's monitor callback.
            DefaultNetworkListener.start(this) { network ->
                if (network == null) {
                    SagerNet.underlyingNetwork = null
                    DataStore.vpnService?.updateUnderlyingNetwork()
                    return@start
                }
                SagerNet.connectivity.getLinkProperties(network)?.also { link ->
                    SagerNet.underlyingNetwork = network
                    DataStore.vpnService?.updateUnderlyingNetwork()
                    val oldName = upstreamInterfaceName
                    if (oldName != link.interfaceName) {
                        Logs.d("Network changed: $oldName -> ${link.interfaceName}")
                        upstreamInterfaceName = link.interfaceName
                    }
                }
            }
        }

        suspend fun lateInit() {
            data.notification?.postConnected()
            // After the core is connected and the mixed inbound listens: start the root eBPF helper and/or apply
            // the global HTTP proxy. Failures propagate to startRunner's failRunner so the user sees why.
            // runInterruptible: a stop cancels the job, which must interrupt the helper's 30 s readiness wait and
            // the root probe instead of letting stopRunner's cancelAndJoin() block on them.
            runInterruptible(Dispatchers.IO) { io.nekohasekai.sagernet.root.RootRuntime.onServiceConnected() }
        }

        /** Wi-Fi rules (route, DNS or rule-set ones) need location access and a fresh Wi-Fi state on roaming. */
        fun watchWifiRules(proxy: ProxyInstance) {
            this as Context
            val box = proxy.boxOrNull ?: return
            if (!box.needWIFIState()) {
                PlatformNotifications.cancelWifiRulesInactive(this)
                return
            }
            data.wifiMonitor = WifiStateAccess.Monitor(this) { box.updateWIFIState() }.also { it.start() }
            if (WifiStateAccess.status(this) == WifiStateAccess.Status.OK) {
                PlatformNotifications.cancelWifiRulesInactive(this)
            } else {
                PlatformNotifications.wifiRulesInactive(this)
            }
        }

        /** Always-on VPN starts the service by itself; without a profile it can only explain why nothing connects. */
        fun onNoProfile() {}

        /** System-initiated recovery (START_STICKY) may run even when the desired-running flag is not set. */
        fun shouldRecoverOnSystemRestart(): Boolean = false

        fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
            val systemRestart = intent == null
            if (!ServiceLifecyclePolicy.shouldStartOnCommand(
                    intentIsNull = systemRestart,
                    desiredRunning = DataStore.serviceDesiredRunning,
                    alwaysOnVpn = shouldRecoverOnSystemRestart(),
                )
            ) {
                Logs.i("$tag: ignoring stale sticky restart (not desired anymore)")
                // A sticky restart may still be delivered as a foreground-service start; satisfy the
                // startForeground contract before stopping so the process is not killed by the system.
                if (data.notification == null) data.notification = createNotification("")
                // The receiver is normally registered by startProxy(); register it before stopRunner so a
                // kill-switch hold after this stale restart can still receive KILL_SWITCH_OFF.
                ensureServiceReceiver()
                stopRunner()
                return Service.START_NOT_STICKY
            }
            DataStore.baseService = this
            // An accepted start (explicit, sticky recovery or always-on) is now the desired state.
            data.ownsDesiredState = true
            DataStore.serviceDesiredRunning = true

            when (data.state) {
                State.Stopped -> startProxy()
                // startForeground now, as this start requires; the stop then ends in a start instead of stopSelf.
                State.Stopping -> {
                    if (data.notification == null) {
                        val title = (this as Context).getString(R.string.notification_switching)
                        data.notification = createNotification(title)
                    }
                    data.stopRequested = false
                    data.startRequested = true
                }

                else -> {}
            }
            return Service.START_STICKY
        }

        /** Registers the signed action receiver once for this service instance. */
        fun ensureServiceReceiver() {
            if (data.closeReceiverRegistered) return
            this as Context
            val filter = IntentFilter().apply {
                addAction(Action.RELOAD)
                addAction(Intent.ACTION_SHUTDOWN)
                addAction(Action.CLOSE)
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
                addAction(Action.RESET_UPSTREAM_CONNECTIONS)
                addAction(Action.SWITCH_NEXT)
                addAction(Action.SWITCH_PREVIOUS)
                addAction(Action.SWITCH_PROFILE)
                addAction(Action.REFRESH_WIFI_STATE)
                addAction(Action.REFRESH_NOTIFICATION)
                addAction(Action.KILL_SWITCH_OFF)
            }
            registerReceiver(
                data.receiver,
                filter,
                "$packageName.SERVICE",
                null,
                Context.RECEIVER_EXPORTED
            )
            data.closeReceiverRegistered = true
        }

        /** Starts the selected profile; the notification and the receiver of a restart are reused. */
        fun startProxy() {
            DataStore.baseService = this
            val data = data
            val profile = SagerDatabase.proxyDao.getById(DataStore.selectedProxy)
            this as Context
            if (profile == null) { // gracefully shutdown: https://stackoverflow.com/q/47337857/2245107
                if (data.notification == null) data.notification = createNotification("")
                onNoProfile()
                stopRunner(false, getString(R.string.profile_empty))
                return
            }
            PlatformNotifications.cancelAlwaysOnNoProfile(this)
            PlatformNotifications.cancelServiceStartBlocked(this)

            val proxy = ProxyInstance(profile, this)
            proxy.deferRuleSets = DeferredRuleSets.consume()
            data.proxy = proxy
            // The service has a valid profile and is about to run: persist the user's desired state for recovery.
            data.ownsDesiredState = true
            DataStore.serviceDesiredRunning = true
            BootReceiver.enabled = DataStore.rememberEnable
            ensureServiceReceiver()

            if (DataStore.serviceError.isNotEmpty()) {
                DataStore.serviceError = ""
                DataStore.serviceErrorDns = false
                DataStore.serviceErrorRuleSets = false
            }
            // Before this start's notification: a VpnService held by the kill switch shares its id and removes it.
            killSwitchBeforeStart()
            data.changeState(State.Connecting)
            // startForeground before anything can stop the service (see the link above).
            val title = ServiceNotification.genTitle(profile)
            val notification = data.notification
            if (notification == null) {
                data.notification = createNotification(title)
            } else {
                runOnMainDispatcher { notification.refresh(title) }
            }
            data.connectingJob = CoroutineScope(Dispatchers.Main).launch {
                try {
                    preInit()
                    // runInterruptible: a stop must interrupt the root probe (su prompt, rish) instead of waiting
                    // out its timeouts inside stopRunner's cancelAndJoin().
                    runInterruptible(Dispatchers.IO) { io.nekohasekai.sagernet.root.RootRuntime.preflight(profile) }
                    withContext(coreDispatcher) { proxy.init() }
                    DataStore.currentProfile = profile.id
                    DataStore.runningProfiles = proxy.config.involvedProfileIds.map { it.toString() }
                    DataStore.runningRouteId = proxy.routeId

                    withContext(coreDispatcher) { startProcesses() }
                    data.changeState(State.Connected)
                    runCatching { watchWifiRules(proxy) }.onFailure { Logs.w(it) }

                    lateInit()
                } catch (_: CancellationException) { // if the job was cancelled, it is canceller's responsibility to call stopRunner
                } catch (_: UnknownHostException) {
                    failRunner(getString(R.string.invalid_server))
                } catch (exc: LocalDnsFailedException) {
                    failRunner(
                        if (exc.servers.isEmpty()) getString(R.string.local_dns_failed_system)
                        else getString(R.string.local_dns_failed, exc.servers),
                        dnsSettings = true,
                    )
                } catch (exc: RuleSetDownloadFailedException) {
                    failRunner(
                        getString(R.string.rule_set_deferred_failed, DeferredRuleSets.describe(exc.readableMessage)),
                        ruleSets = true,
                    )
                } catch (exc: Throwable) {
                    // gomobile surfaces Go errors as go.Universe$proxyerror: message only, no stack worth logging
                    if (exc.javaClass.name.endsWith("proxyerror")) {
                        Logs.w(exc.readableMessage)
                    } else {
                        Logs.w(exc)
                    }
                    failRunner("${getString(R.string.service_failed)} ${exc.readableMessage}")
                } finally {
                    data.connectingJob = null
                }
            }
        }
    }

}
