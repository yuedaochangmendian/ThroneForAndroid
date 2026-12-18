package io.nekohasekai.sagernet.matsuri

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import io.nekohasekai.sagernet.utils.DefaultNetworkListener
import io.nekohasekai.sagernet.utils.PackageCache
import io.nekohasekai.sagernet.utils.WifiStateAccess
import io.throneproj.mobile.ConnectionOwner
import io.throneproj.mobile.InterfaceUpdateListener
import io.throneproj.mobile.LocalDNSTransport
import io.throneproj.mobile.Mobile
import io.throneproj.mobile.NetworkInterfaceIterator
import io.throneproj.mobile.PlatformInterface
import io.throneproj.mobile.StringIterator
import io.throneproj.mobile.TunOptions
import io.throneproj.mobile.WIFIState
import kotlinx.coroutines.runBlocking
import io.nekohasekai.sagernet.matsuri.net.LocalResolverImpl
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import io.throneproj.mobile.NetworkInterface as CoreNetworkInterface
import io.throneproj.mobile.Notification as CoreNotification

class NativeInterface : PlatformInterface {

    override fun localDNSTransport(): LocalDNSTransport? = try {
        LocalResolverImpl
    } catch (_: Throwable) {
        null
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    // Test boxes run in this process while no VPN service exists; their sockets then take the plain
    // dial path, which is what those tests want, so a missing service is not an error.
    override fun autoDetectInterfaceControl(fd: Int) {
        DataStore.vpnService?.protect(fd)
    }

    override fun openTun(options: TunOptions): Int {
        val service = DataStore.vpnService ?: error(
            "android: no VpnService (mode=${DataStore.serviceMode}, rootEbpf=${DataStore.rootEbpf}, " +
                "running=${DataStore.baseService?.javaClass?.simpleName ?: "none"}; " +
                "VPN permission or another VPN conflict)"
        )
        return service.openTun(options)
    }

    override fun useProcFS(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            error("android: connection owner lookup requires API 29")
        }
        val uid = SagerNet.connectivity.getConnectionOwnerUid(
            ipProtocol,
            InetSocketAddress(sourceAddress, sourcePort),
            InetSocketAddress(destinationAddress, destinationPort),
        )
        if (uid == Process.INVALID_UID) error("android: connection owner not found")
        return ConnectionOwner().apply {
            userId = uid
            setAndroidPackageNames(packageNamesOf(uid).toStringIterator())
        }
    }

    // Below API 29 the core finds the owner's uid through procfs and asks for its packages here.
    override fun packageNamesByUid(uid: Int): StringIterator = packageNamesOf(uid).toStringIterator()

    private fun packageNamesOf(uid: Int): List<String> {
        if (uid % PackageCache.PER_USER_RANGE <= 1000) return listOf("android")
        return PackageCache.snapshot().packagesOf(uid)
    }

    // Registered synchronously so DefaultInterface() is populated before the box's first dial. The initial
    // report may wait (on the box-starting thread, never on the network callback thread) for a brief interface
    // lookup retry, which runs on ifaceRetryHandler.
    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val initial = CountDownLatch(1)
        val called = AtomicBoolean(false)
        val state = reportState(listener)
        val settle: () -> Unit = { initial.countDown() }
        synchronized(state) { state.settled.add(settle) }
        runBlocking {
            DefaultNetworkListener.start(listener) { network ->
                called.set(true)
                checkDefaultInterfaceUpdate(listener, network)
            }
        }
        if (called.get()) {
            try {
                initial.await(INTERFACE_INITIAL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        } else {
            synchronized(state) { state.settled.remove(settle) }
        }
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val state = synchronized(ifaceReportStates) { ifaceReportStates.remove(listener) }
        if (state != null) {
            val callbacks = synchronized(state) {
                state.token++
                state.settled.toList().also { state.settled.clear() }
            }
            callbacks.forEach { runCatching { it() } }
        }
        runBlocking {
            DefaultNetworkListener.stop(listener)
        }
    }

    private class IfaceReportState {
        var name: String? = null
        var index: Int = Int.MIN_VALUE
        var network: Network? = null
        var isExpensive: Boolean = false

        // Survives clearInterface: the first network after a loss is a switch too, only the very first report is not.
        var reported = false

        /** Invalidates queued retries when a newer update, clear or close arrives. */
        var token = 0
        val settled = ArrayList<() -> Unit>()
    }

    private val ifaceReportStates = Collections.synchronizedMap(
        WeakHashMap<InterfaceUpdateListener, IfaceReportState>()
    )

    private val ifaceRetryHandler: Handler by lazy {
        Handler(HandlerThread("NativeInterface-iface").apply { start() }.looper)
    }

    @Volatile
    private var lastResetNetwork: Network? = null

    private fun reportState(listener: InterfaceUpdateListener): IfaceReportState =
        synchronized(ifaceReportStates) {
            ifaceReportStates.getOrPut(listener) { IfaceReportState() }
        }

    private fun clearInterface(listener: InterfaceUpdateListener, state: IfaceReportState, expectedToken: Int? = null) {
        val notify = synchronized(state) {
            if (expectedToken != null && state.token != expectedToken) return@synchronized false
            state.name = null
            state.index = Int.MIN_VALUE
            state.network = null
            state.isExpensive = false
            true
        }
        if (notify) listener.updateDefaultInterface("", -1, false, false)
    }

    private fun settle(state: IfaceReportState, token: Int? = null) {
        val callbacks = synchronized(state) {
            when {
                token != null && state.token != token -> emptyList()
                state.settled.isEmpty() -> emptyList()
                else -> {
                    val copy = ArrayList(state.settled)
                    state.settled.clear()
                    copy
                }
            }
        }
        for (callback in callbacks) runCatching { callback() }
    }

    private fun checkDefaultInterfaceUpdate(listener: InterfaceUpdateListener, network: Network?) {
        val state = reportState(listener)
        val token = synchronized(state) { ++state.token }
        if (network == null) {
            clearInterface(listener, state, token)
            settle(state, token)
            return
        }
        tryReportInterface(listener, state, network, token, 0)
    }

    // One non-blocking lookup attempt; LinkProperties / NetworkInterface may lag behind the callback briefly.
    private fun tryReportInterface(
        listener: InterfaceUpdateListener, state: IfaceReportState, network: Network, token: Int, attempt: Int,
    ) {
        synchronized(state) { if (state.token != token) return }
        val linkProperties = SagerNet.connectivity.getLinkProperties(network)
        val interfaceIndex = if (linkProperties != null) {
            try {
                NetworkInterface.getByName(linkProperties.interfaceName)?.index
            } catch (_: Exception) {
                null
            }
        } else null
        if (linkProperties == null || interfaceIndex == null) {
            if (attempt + 1 < INTERFACE_RETRY_ATTEMPTS) {
                ifaceRetryHandler.postDelayed({
                    tryReportInterface(listener, state, network, token, attempt + 1)
                }, INTERFACE_RETRY_MS)
            } else {
                Logs.w("checkDefaultInterfaceUpdate exhausted retries for $network")
                clearInterface(listener, state, token)
                settle(state, token)
            }
            return
        }
        val capabilities = SagerNet.connectivity.getNetworkCapabilities(network)
        val isExpensive = capabilities?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                !it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } ?: false
        var notify = false
        var changed = false
        synchronized(state) {
            if (state.token != token) return
            val sameInterface = state.name == linkProperties.interfaceName && state.index == interfaceIndex &&
                state.network == network
            // Capability-change storms repeat the same interface; skip them without a JNI round trip. A metering
            // change alone (a Wi-Fi marked metered) is still reported so the core re-reads its interfaces, but is no switch.
            if (!sameInterface || state.isExpensive != isExpensive) {
                changed = !sameInterface && state.reported
                state.reported = true
                state.name = linkProperties.interfaceName
                state.index = interfaceIndex
                state.network = network
                state.isExpensive = isExpensive
                notify = true
            }
        }
        if (notify) {
            listener.updateDefaultInterface(linkProperties.interfaceName, interfaceIndex, isExpensive, false)
            if (changed) onDefaultInterfaceChanged(network)
        }
        settle(state, token)
    }

    // Every box in this process has its own listener, so the user's "reset on network change"
    // switch is applied once per new network to the running VPN instance only. The reset runs
    // through BaseService's serialized action queue, never racing box close from a callback thread.
    private fun onDefaultInterfaceChanged(network: Network) {
        if (!DataStore.networkChangeResetConnections) return
        if (lastResetNetwork == network) return
        lastResetNetwork = network
        DataStore.baseService?.data?.resetNetworkOnInterfaceChange()
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        @Suppress("DEPRECATION") val networks = SagerNet.connectivity.allNetworks
        val networkInterfaces = NetworkInterface.getNetworkInterfaces().toList()
        val interfaces = mutableListOf<CoreNetworkInterface>()
        for (network in networks) {
            val linkProperties = SagerNet.connectivity.getLinkProperties(network) ?: continue
            val networkCapabilities = SagerNet.connectivity.getNetworkCapabilities(network) ?: continue
            val networkInterface = networkInterfaces.find { it.name == linkProperties.interfaceName } ?: continue
            val boxInterface = CoreNetworkInterface()
            boxInterface.name = linkProperties.interfaceName
            boxInterface.index = networkInterface.index
            runCatching { boxInterface.mtu = networkInterface.mtu }
                .onFailure { Logs.w("failed to get mtu for interface ${boxInterface.name}: $it") }
            boxInterface.addresses = networkInterface.interfaceAddresses.map { it.toPrefix() }.toStringIterator()
            boxInterface.dnsServer = linkProperties.dnsServers.mapNotNull { it.hostAddress }.toStringIterator()
            boxInterface.gateway = linkProperties.routes.filter { it.isDefaultRoute }
                .mapNotNull { it.gateway?.hostAddress }.toStringIterator()
            boxInterface.type = when {
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Mobile.InterfaceTypeWIFI
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Mobile.InterfaceTypeCellular
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Mobile.InterfaceTypeEthernet
                else -> Mobile.InterfaceTypeOther
            }
            var dumpFlags = 0
            if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                dumpFlags = OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            if (networkInterface.isLoopback) dumpFlags = dumpFlags or OsConstants.IFF_LOOPBACK
            if (networkInterface.isPointToPoint) dumpFlags = dumpFlags or OsConstants.IFF_POINTOPOINT
            if (networkInterface.supportsMulticast()) dumpFlags = dumpFlags or OsConstants.IFF_MULTICAST
            boxInterface.flags = dumpFlags
            boxInterface.metered =
                !networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            interfaces.add(boxInterface)
        }
        return InterfaceArray(interfaces.iterator())
    }

    private class InterfaceArray(
        private val iterator: Iterator<CoreNetworkInterface>,
    ) : NetworkInterfaceIterator {
        override fun hasNext(): Boolean = iterator.hasNext()
        override fun next(): CoreNetworkInterface = iterator.next()
    }

    // Callbacks whose generated Java method declares no exception must never throw: gomobile does not check or
    // clear a Java exception for them, so it would stay pending on the Go-owned JNI thread.
    override fun readWIFIState(): WIFIState? = try {
        val (ssid, bssid) = WifiStateAccess.read(app)
        WIFIState(ssid, bssid)
    } catch (_: Throwable) {
        null
    }

    override fun clearDNSCache() {
    }

    override fun sendNotification(notification: CoreNotification) {
        val channel = notification.typeName.ifBlank { "core" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            SagerNet.notification.createNotificationChannel(
                NotificationChannel(channel, channel, NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val builder = NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_throne_tile)
            .setContentTitle(notification.title)
            .setContentText(listOf(notification.subtitle, notification.body).filter { it.isNotBlank() }.joinToString("\n"))
            .setAutoCancel(true)
        if (notification.openURL.isNotBlank()) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    app, 0, Intent(Intent.ACTION_VIEW, notification.openURL.toUri()),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        SagerNet.notification.notify(notification.identifier, notification.typeID, builder.build())
    }

    override fun cancelNotification(identifier: String, typeID: Int) {
        SagerNet.notification.cancel(identifier, typeID)
    }

    override fun reportRootHelperExit(detail: String) {
        try {
            io.nekohasekai.sagernet.root.RootRuntime.reportAutoRedirectHelperExit(detail)
        } catch (_: Throwable) {
            // gomobile callbacks without a Java error return must never throw.
        }
    }

    private companion object {
        const val INTERFACE_RETRY_ATTEMPTS = 10
        const val INTERFACE_RETRY_MS = 100L
        const val INTERFACE_INITIAL_TIMEOUT_MS = 1500L
    }

}

private fun Iterable<String>.toStringIterator(): StringIterator {
    val values = toList()
    return object : StringIterator {
        private val it = values.iterator()
        override fun hasNext(): Boolean = it.hasNext()
        override fun next(): String = it.next()
        override fun len(): Int = values.size
    }
}

private fun InterfaceAddress.toPrefix(): String {
    return if (address is Inet6Address) {
        "${Inet6Address.getByAddress(address.address).hostAddress}/${networkPrefixLength}"
    } else {
        "${address.hostAddress}/${networkPrefixLength}"
    }
}
