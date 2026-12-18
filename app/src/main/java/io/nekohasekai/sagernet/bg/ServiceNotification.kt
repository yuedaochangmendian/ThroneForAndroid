package io.nekohasekai.sagernet.bg

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileOrder
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.ktx.getColorAttr
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnMainDispatcher
import io.nekohasekai.sagernet.utils.Theme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

/**
 * User can customize visibility of the connection notification since Android 8.
 * The default visibility:
 *
 * Android 8.x: service-vpn-visible is LOW so the connection status and actions stay reachable
 * VPN:         uses service-vpn-visible (low importance); Android still shows its own VPN indicator
 * Other:       always visible
 *
 * See also: https://github.com/aosp-mirror/platform_frameworks_base/commit/070d142993403cc2c42eca808ff3fafcee220ac4
 */
class ServiceNotification(
    private val service: BaseService.Interface, title: String,
    channel: String, visible: Boolean = false,
) : BroadcastReceiver() {
    companion object {
        const val notificationId = 1
        const val MAX_ACTIONS = 3
        const val ACTION_STOP = "stop"
        const val ACTION_PREVIOUS = "previous"
        const val ACTION_NEXT = "next"
        const val ACTION_SWITCH = "switch"
        const val ACTION_RESET = "reset"

        /** Visible LOW-importance VPN channel (the old service-vpn channel was MIN and immutable). */
        const val CHANNEL_VPN = "service-vpn-visible"

        val flags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

        val DEFAULT_ACTIONS = listOf(ACTION_STOP, ACTION_NEXT, ACTION_SWITCH)
        private val ACTION_ORDER = listOf(ACTION_STOP, ACTION_PREVIOUS, ACTION_NEXT, ACTION_SWITCH, ACTION_RESET)

        fun notificationActions(): List<String> {
            val stored = DataStore.configurationStore.getStringList(Key.NOTIFICATION_ACTIONS) ?: return DEFAULT_ACTIONS
            return ACTION_ORDER.filter { it in stored }.take(MAX_ACTIONS)
        }

        fun genTitle(ent: ProxyEntity): String {
            val gn = if (DataStore.showGroupInNotification)
                SagerDatabase.groupDao.getById(ent.groupId)?.displayName() else null
            return if (gn == null) ent.displayName() else "[$gn] ${ent.displayName()}"
        }
    }

    var listenPostSpeed = SagerNet.power.isInteractive

    /** Whether the screen is on; the traffic looper stops polling the core while it is off. */
    val screenOn = MutableStateFlow(SagerNet.power.isInteractive)

    /** The speed and totals last posted; an idle tunnel would otherwise re-post the same notification every second. */
    private var postedSpeed: String? = null
    private var postedTotal: String? = null

    suspend fun postNotificationSpeedUpdate(stats: SpeedDisplayData) {
        service as Context
        fun speed(bytes: Long) = service.getString(R.string.speed, Formatter.formatFileSize(service, bytes))
        val direct = showDirectSpeed
        val text = if (direct) {
            service.getString(
                R.string.speed_detail,
                speed(stats.txRateProxy), speed(stats.rxRateProxy), speed(stats.txRateDirect), speed(stats.rxRateDirect),
            )
        } else {
            service.getString(R.string.traffic, speed(stats.txRateProxy), speed(stats.rxRateProxy))
        }
        val total = service.getString(
            R.string.traffic,
            Formatter.formatFileSize(service, stats.txTotal),
            Formatter.formatFileSize(service, stats.rxTotal)
        )
        val changed = useBuilder {
            if (text == postedSpeed && total == postedTotal) return@useBuilder false
            postedSpeed = text
            postedTotal = total
            it.setStyle(if (direct) NotificationCompat.BigTextStyle().bigText(text) else null)
            it.setContentText(text)
            it.setSubText(total)
            true
        }
        if (changed) update()
    }

    suspend fun postNotificationTitle(newTitle: String) {
        useBuilder {
            title = newTitle
            it.setContentTitle(newTitle)
        }
        update()
    }

    /** A restart in place: the new profile's title and buttons, and no speed of the old one. */
    suspend fun refresh(newTitle: String) {
        blocking = false
        updateActions()
        useBuilder {
            title = newTitle
            it.setContentTitle(newTitle)
            it.setContentText(null)
            it.setSubText(null)
            it.setStyle(null)
            postedSpeed = null
            postedTotal = null
        }
        update()
    }

    /** Stopped behind the kill switch: its title and the one button that turns it off. */
    suspend fun postBlocking() {
        service as Context
        blocking = true
        updateActions()
        useBuilder {
            title = service.getString(R.string.kill_switch_blocking)
            it.setContentTitle(title)
            it.setContentText(null)
            it.setSubText(null)
            it.setStyle(null)
            it.setProgress(0, 0, false)
            it.priority = NotificationCompat.PRIORITY_LOW
            postedSpeed = null
            postedTotal = null
        }
        update()
    }

    suspend fun postConnected() {
        updateActions()
        useBuilder { it.priority = NotificationCompat.PRIORITY_LOW }
        update()
    }

    /**
     * The notification settings changed: buttons and speed style are read again, and [newTitle] (the profile title
     * under the new group setting) replaces [oldTitle] only while that one is shown, not a switching or measuring one.
     */
    suspend fun reloadSettings(oldTitle: String?, newTitle: String?) {
        showDirectSpeed = DataStore.showDirectSpeed
        updateActions()
        useBuilder {
            if (newTitle != null && title == oldTitle) {
                title = newTitle
                it.setContentTitle(newTitle)
            }
            postedSpeed = null
        }
        update()
    }

    @Volatile
    private var showDirectSpeed = DataStore.showDirectSpeed

    @Volatile
    private var blocking = false

    private var title: String = title

    @Volatile
    private var closed = false

    private val builder = NotificationCompat.Builder(service as Context, channel)
        .setWhen(0)
        .setTicker(service.getString(R.string.forward_success))
        .setContentTitle(title)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setContentIntent(SagerNet.configureIntent(service))
        .setSmallIcon(R.drawable.ic_throne_tile)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setPriority(if (visible) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_MIN)

    private val buildLock = Mutex()

    private suspend fun <T> useBuilder(f: (NotificationCompat.Builder) -> T): T = buildLock.withLock { f(builder) }

    init {
        service as Context

        Theme.apply(app)
        Theme.apply(service)
        builder.color = service.getColorAttr(R.attr.colorPrimary)

        ContextCompat.registerReceiver(
            service as Context,
            this,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        runOnMainDispatcher {
            updateActions()
            val failure = show()
            if (failure != null) {
                // Let startProxy finish creating the connecting job before the failure stops it; otherwise
                // an immediate main-dispatcher coroutine would run failRunner reentrantly inside createNotification.
                yield()
                // Ignore a failure from an old notification that was already destroyed/replaced. A replacement
                // notification created during State.Stopping is still current, so failRunner's stopRunner cancels
                // the pending in-place start instead of leaving a never-foregrounded notification to be reused.
                if (!closed && service.data.notification === this@ServiceNotification) {
                    val context = service as Context
                    service.failRunner(
                        context.getString(R.string.service_failed) + " " + failure.readableMessage
                    )
                }
            }
        }
    }

    private suspend fun updateActions() {
        service as Context
        val actions = notificationActions()
        val profileId = service.data.proxy?.profile?.id ?: DataStore.selectedProxy
        val canCycle = (ACTION_NEXT in actions || ACTION_PREVIOUS in actions) && ProfileOrder.canCycle(profileId)
        useBuilder {
            it.clearActions()
            if (blocking) {
                it.addAction(
                    broadcastAction(
                        R.drawable.ic_notification_stop, service.getText(R.string.kill_switch_disable),
                        Action.KILL_SWITCH_OFF, 6,
                    )
                )
                return@useBuilder
            }
            for (action in actions) when (action) {
                ACTION_STOP -> it.addAction(
                    broadcastAction(R.drawable.ic_notification_stop, service.getText(R.string.stop), Action.CLOSE, 1)
                )

                ACTION_PREVIOUS -> if (canCycle) it.addAction(
                    broadcastAction(
                        R.drawable.ic_notification_previous, service.getText(R.string.notification_previous),
                        Action.SWITCH_PREVIOUS, 2,
                    )
                )

                ACTION_NEXT -> if (canCycle) it.addAction(
                    broadcastAction(
                        R.drawable.ic_notification_next, service.getText(R.string.notification_next),
                        Action.SWITCH_NEXT, 3,
                    )
                )

                ACTION_SWITCH -> it.addAction(
                    NotificationCompat.Action.Builder(
                        R.drawable.ic_notification_switch, service.getText(R.string.notification_switch),
                        PendingIntent.getActivity(
                            service, 4,
                            io.nekohasekai.sagernet.coui.MainActivity.switchIntent(service),
                            flags,
                        )
                    ).setShowsUserInterface(true).build()
                )

                ACTION_RESET -> it.addAction(
                    broadcastAction(
                        R.drawable.ic_notification_reset, service.getText(R.string.reset_connections),
                        Action.RESET_UPSTREAM_CONNECTIONS, 5,
                    )
                )
            }
        }
    }

    private fun broadcastAction(icon: Int, title: CharSequence, action: String, requestCode: Int) =
        NotificationCompat.Action.Builder(
            icon, title, PendingIntent.getBroadcast(
                service as Context, requestCode, Intent(action).setPackage(service.packageName), flags
            )
        ).setShowsUserInterface(false).build()

    override fun onReceive(context: Context, intent: Intent) {
        val on = intent.action == Intent.ACTION_SCREEN_ON || intent.action == Intent.ACTION_USER_PRESENT
        screenOn.value = on
        listenPostSpeed = on
        if (on) rePromote()
    }

    /** Re-asserts the foreground notification after screen-on/unlock in case an OEM demoted it in the background. */
    private fun rePromote() {
        if (closed) return
        runOnMainDispatcher {
            if (closed) return@runOnMainDispatcher
            show()?.let { Logs.w("startForeground re-promote failed", it) }
        }
    }

    /** Returns the exception when the service could not enter the foreground, or null on success. */
    private suspend fun show(): Throwable? =
        useBuilder {
            if (closed) return@useBuilder null
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    (service as Service).startForeground(
                        notificationId,
                        it.build(),
                        FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                } else {
                    (service as Service).startForeground(notificationId, it.build())
                }
                null
            } catch (e: Exception) {
                Logs.w("startForeground failed", e)
                e
            }
        }

    // destroy() takes the same buildLock before setting closed and removing the foreground notification,
    // so a late update can never re-post it after the service is gone.
    private suspend fun update() = useBuilder {
        if (!closed) NotificationManagerCompat.from(service as Service).notify(notificationId, it.build())
    }

    fun destroy() {
        val notification = this
        runBlocking {
            buildLock.withLock {
                if (notification.closed) return@withLock
                notification.closed = true
                notification.listenPostSpeed = false
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        (service as Service).stopForeground(Service.STOP_FOREGROUND_REMOVE)
                    } else {
                        (service as Service).stopForeground(true)
                    }
                } finally {
                    runCatching { (service as Context).unregisterReceiver(notification) }
                }
            }
        }
    }
}
