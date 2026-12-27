package com.vknxworks.sendctrl.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import com.vknxworks.sendctrl.net.NetHooks
import java.net.InetAddress
import android.net.wifi.WifiManager
import com.vknxworks.sendctrl.data.settings.AppSettings
import com.vknxworks.sendctrl.data.settings.SettingsRepository
import com.vknxworks.sendctrl.net.Config
import com.vknxworks.sendctrl.net.Decision
import com.vknxworks.sendctrl.net.Device
import com.vknxworks.sendctrl.net.DeviceType
import com.vknxworks.sendctrl.net.Engine
import com.vknxworks.sendctrl.net.Event
import com.vknxworks.sendctrl.net.Ifaces
import com.vknxworks.sendctrl.net.Item
import com.vknxworks.sendctrl.net.Request
import com.vknxworks.sendctrl.net.Transfer
import com.vknxworks.sendctrl.net.TransferState
import com.vknxworks.sendctrl.net.WebRequest
import com.vknxworks.sendctrl.service.Notifier
import com.vknxworks.sendctrl.service.ReceiveService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Something that arrived while you were looking: the app opens a screen for it. */
sealed interface Arrival {
    data class Incoming(val session: String) : Arrival
    data class Message(val id: String) : Arrival
}

/** A message that arrived (kept while SendCtrl runs, for its screen and Reply). */
data class Received(val id: String, val sender: Device?, val alias: String, val text: String)

data class ServerState(val running: Boolean = false, val error: String? = null, val multicast: Boolean = false)

/**
 * SendCtrl's LocalSend engine and what the screens show of it: devices, requests, transfers, the selection to send.
 * It receives while SendCtrl is open, and in the background only with "Run in the background" on (a foreground
 * service), or while a transfer still runs. Notifications for requests, messages and received files when SendCtrl
 * isn't on screen.
 */
class Hub(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val secrets: Secrets,
    val history: History,
) {
    private var engine: Engine? = null
    private val starting = CompletableDeferred<Engine>()
    private val launched = java.util.concurrent.atomic.AtomicBoolean(false)

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices
    private val _requests = MutableStateFlow<Map<String, Request>>(emptyMap())
    val requests: StateFlow<Map<String, Request>> = _requests
    private val _transfers = MutableStateFlow<Map<String, Transfer>>(emptyMap())
    val transfers: StateFlow<Map<String, Transfer>> = _transfers
    private val _server = MutableStateFlow(ServerState())
    val server: StateFlow<ServerState> = _server
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning
    private val _pin = MutableStateFlow<Event.PinNeeded?>(null)
    val pinPrompt: StateFlow<Event.PinNeeded?> = _pin
    private val _web = MutableStateFlow<List<WebRequest>>(emptyList())
    val webRequests: StateFlow<List<WebRequest>> = _web
    private val _webClients = MutableStateFlow<List<String>>(emptyList())
    val webClients: StateFlow<List<String>> = _webClients
    private val _sharing = MutableStateFlow(false)
    val sharing: StateFlow<Boolean> = _sharing
    private val _addresses = MutableStateFlow<List<String>>(emptyList())
    /** This phone's IPv4 addresses (Wi-Fi, hotspot, Ethernet). */
    val addresses: StateFlow<List<String>> = _addresses
    private val _fingerprint = MutableStateFlow("")
    /** This device's ID as other devices see it. */
    val fingerprint: StateFlow<String> = _fingerprint
    private val _port = MutableStateFlow(0)
    val port: StateFlow<Int> = _port
    private val arrivals = MutableSharedFlow<Arrival>(extraBufferCapacity = 16)
    val arrived: SharedFlow<Arrival> = arrivals
    private val messages = HashMap<String, Received>()

    /** What you picked to send (kept across screens until sent or cleared). */
    val selection = MutableStateFlow<List<Item>>(emptyList())
    /** What didn't come along over a new start of the app: some names, and how many there are. */
    val lostPicks = MutableStateFlow<Pair<List<String>, Int>?>(null)
    /** Set once the selection of before a new start was asked for. */
    val picksAsked = java.util.concurrent.atomic.AtomicBoolean(false)
    /** The selection of before a new start, while it is being read. */
    @Volatile var picksBefore: android.os.Bundle? = null
    private val sent = SentItems()

    /** What is still to be sent: without what went out whole to every device it was sent to. */
    fun toKeep(): List<Item> = selection.value.filterNot { it in sent }

    /** "Forgot PIN?": nothing that was picked stays. */
    fun forgetPicks() {
        picksBefore = null
        selection.value = emptyList()
        lostPicks.value = null
    }
    /** Devices ticked in "Multiple" mode. */
    val picked = MutableStateFlow<Set<String>>(emptySet())

    @Volatile var foreground = false
        private set
    private var multicastLock: WifiManager.MulticastLock? = null

    /** This phone's identity can't be opened, so there is no engine: with another one, other devices wouldn't know it. */
    val unreadable: StateFlow<Boolean> = secrets.unreadable
    val mayStartNew: StateFlow<Boolean> = secrets.mayStartNew

    val identitySaved: Boolean get() = secrets.saved

    /** Starts the engine once (its identity is read or made off the main thread), and follows the settings. */
    fun start() {
        if (!launched.compareAndSet(false, true)) return
        run {
            scope.launch(Dispatchers.IO) {
                settings.known.first { it }
                // "Run in the background" says so too, for as long as it lasts.
                val saying = scope.launch { secrets.unreadable.collect { ReceiveService.progress(context, null) } }
                val id = secrets.identity()
                saying.cancel()
                ReceiveService.progress(context, null)
                val s = settings.settings.value
                val e = Engine(config(s), id, s.httpToken, Saving(context) { settings.settings.value.destination }, history, ::onEvent)
                engine = e
                starting.complete(e)
                _fingerprint.value = e.fingerprint
                refreshAddresses()
                watchNetwork()
                scope.launch {
                    kotlinx.coroutines.flow.combine(settings.settings, receiveOpen, _requests, _transfers) { st, _, _, _ -> config(st) }.distinctUntilChanged().collect { c ->
                        e.setConfig(c)
                        _port.value = c.port
                        _fingerprint.value = e.fingerprint
                    }
                }
                scope.launch { settings.settings.map { it.background }.distinctUntilChanged().collect { update() } }
                // A restored settings file can turn the share menu entry on or off too.
                scope.launch { settings.settings.map { it.shareMenu }.distinctUntilChanged().collect { com.vknxworks.sendctrl.ui.settings.ShareMenu.apply(context, it) } }
                update()
            }
        }
    }

    /** The engine, once it's there. */
    suspend fun engine(): Engine = engine ?: starting.await()

    private fun config(s: AppSettings): Config {
        val pin = if (s.requirePin) secrets.receivePin() ?: UUID.randomUUID().toString() else null
        return Config(
            alias = s.alias.trim().ifEmpty { "SendCtrl" },
            model = s.deviceModel.trim().ifEmpty { null },
            kind = DeviceType.parse(s.deviceType),
            port = s.port,
            https = s.https,
            group = s.multicastGroup,
            // Without the PIN (the key is gone), refuse rather than receive without it.
            pin = pin,
            quickSave = s.quickSave,
            favorites = s.favorites.map { it.fingerprint }.toSet(),
            verifyChecksums = s.verifyChecksums,
            createChecksums = s.createChecksums,
            saveHistory = s.saveHistory,
            timeoutMs = s.discoveryTimeoutMs,
            // "Visible only while Receive is open": the server and the answers to announcements stop while the
            // Receive tab isn't on screen, unless something is coming in or waiting for your answer.
            receive = s.receive && (!s.visibleOnReceiveOnly || receiveOpen.value || busyReceiving()),
        )
    }

    /** The Receive tab is on screen (set by it). */
    val receiveOpen = MutableStateFlow(false)

    private fun busyReceiving(): Boolean = _requests.value.isNotEmpty() || _transfers.value.values.any { it.incoming && !it.state.ended }

    /** The receive PIN changed: tell the engine. */
    fun pinChanged() {
        val e = engine ?: return
        scope.launch(Dispatchers.IO) { e.setConfig(config(settings.settings.value)) }
    }

    private val active: Boolean get() = _transfers.value.values.any { !it.state.ended }

    /**
     * Listens while SendCtrl is on screen, in the background with "Run in the background", during a transfer and
     * while sharing by link; otherwise it stops listening.
     */
    private fun update() {
        val e = engine ?: return
        val bg = settings.settings.value.background
        val wanted = foreground || bg || active || _sharing.value
        // Listening includes hearing other devices' announcements, which many phones' Wi-Fi drops without the lock.
        holdMulticast(wanted)
        if (wanted) e.start() else e.shutdown()
        if (bg || active) ReceiveService.start(context) else ReceiveService.stop(context)
    }

    fun setForeground(on: Boolean) {
        foreground = on
        if (on) {
            start()
            refreshAddresses()
        }
        update()
        // Coming back on screen: tell the others again, as LocalSend does when its page opens.
        if (on) engine?.announce()
    }

    // ---------- Events ----------

    private fun onEvent(ev: Event) {
        when (ev) {
            is Event.Devices -> _devices.value = ev.list
            is Event.Incoming -> {
                _requests.value = _requests.value + (ev.request.session to ev.request)
                if (foreground) arrivals.tryEmit(Arrival.Incoming(ev.request.session)) else Notifier.request(context, ev.request)
            }
            is Event.RequestGone -> {
                val r = _requests.value[ev.session]
                _requests.value = _requests.value - ev.session
                Notifier.cancel(context, Notifier.requestId(ev.session))
                if (r != null) gone.tryEmit(r)
            }
            is Event.Message -> {
                val id = UUID.randomUUID().toString()
                synchronized(messages) { messages[id] = Received(id, ev.sender, ev.sender.alias, ev.text) }
                if (foreground) arrivals.tryEmit(Arrival.Message(id)) else Notifier.message(context, id, ev.sender.alias, ev.text)
            }
            is Event.TransferUpdate -> {
                val t = ev.transfer
                val before = _transfers.value[t.id]
                _transfers.value = _transfers.value + (t.id to t)
                if (t.incoming) Notifier.cancel(context, Notifier.requestId(t.id)) else sent.update(t)
                if (t.state.ended && before?.state?.ended != true) {
                    if (!foreground) Notifier.ended(context, t)
                    scope.launch { update() }
                } else if (before == null || before.state != t.state) {
                    scope.launch { update() }
                }
                ReceiveService.progress(context, _transfers.value.values.firstOrNull { !it.state.ended })
            }
            is Event.PinNeeded -> _pin.value = ev
            is Event.Server -> {
                _server.value = _server.value.copy(running = ev.running, error = ev.error)
                engine?.let { _fingerprint.value = it.fingerprint; _port.value = it.boundPort }
            }
            is Event.Multicast -> _server.value = _server.value.copy(multicast = ev.ok)
            is Event.Web -> {
                _web.value = _web.value + ev.request
                if (!foreground) Notifier.web(context, ev.request)
            }
            Event.WebShare -> _webClients.value = engine?.webClients.orEmpty()
            is Event.Scanning -> _scanning.value = ev.on
        }
    }

    /** Requests the sender withdrew (for a toast on its screen). */
    val gone = MutableSharedFlow<Request>(extraBufferCapacity = 4)

    fun message(id: String): Received? = synchronized(messages) { messages[id] }

    /** A message from the history, for its screen. */
    fun showMessage(alias: String, text: String): String {
        val id = UUID.randomUUID().toString()
        synchronized(messages) { messages[id] = Received(id, null, alias, text) }
        return id
    }

    fun transfer(id: String): Transfer? = _transfers.value[id] ?: engine?.transfer(id)

    // ---------- Actions ----------

    /** Accept (the files ticked, or all) or decline, from the request screen or a notification. */
    fun decide(session: String, accept: Set<String>, destination: String? = null) {
        _requests.value = _requests.value - session
        Notifier.cancel(context, Notifier.requestId(session))
        val e = engine ?: return
        e.decide(session, Decision(accept, destination))
    }

    /** Accept everything into the usual folder (the notification's Accept). */
    fun acceptAll(session: String) {
        val r = _requests.value[session] ?: return
        decide(session, r.files.map { it.id }.toSet())
    }

    fun answerPin(pin: String?) {
        _pin.value?.reply?.complete(pin)
        _pin.value = null
    }

    fun decideWeb(session: String, accept: Boolean) {
        _web.value = _web.value.filterNot { it.session == session }
        Notifier.cancel(context, Notifier.webId(session))
        engine?.decideWeb(session, accept)
    }

    fun cancel(id: String) {
        engine?.cancel(id)
    }

    /** Sends the selection to [devices]; returns the transfers' IDs. */
    fun send(devices: List<Device>, items: List<Item> = selection.value): List<String> {
        val e = engine ?: return emptyList()
        if (items.isEmpty()) return emptyList()
        val ids = devices.map { e.send(it, items) }
        sent.sending(ids, items)
        ids.forEach { id -> _transfers.value[id]?.let { sent.update(it) } }
        ReceiveService.start(context)
        return ids
    }

    fun refresh() {
        _devices.value = emptyList()
        engine?.refresh()
    }

    fun scan() {
        engine?.scan()
    }

    /** Adds a device by address. Blocking: call it off the main thread. */
    fun probe(host: String, port: Int): Device? = runCatching { engine?.probe(host, port) }.getOrNull()

    fun startWebShare(items: List<Item>, autoAccept: Boolean) {
        _sharing.value = true
        _webClients.value = emptyList()
        update()
        engine?.startWebShare(items, autoAccept)
    }

    fun stopWebShare() {
        _sharing.value = false
        _web.value = emptyList()
        engine?.stopWebShare()
        update()
    }

    fun setWebAutoAccept(on: Boolean) = engine?.setWebAutoAccept(on)

    /** Stop SendCtrl: no receiving until it's opened again. */
    fun stopAll() {
        holdMulticast(false)
        engine?.shutdown()
        ReceiveService.stop(context)
    }

    /**
     * The Wi-Fi multicast lock, held while SendCtrl listens (on screen, with "Run in the background", during a
     * transfer): without it many phones drop multicast to save battery, so other devices' announcements wouldn't
     * arrive and they'd only find each other by scanning. Released when SendCtrl stops listening.
     */
    fun holdMulticast(on: Boolean) {
        synchronized(this) {
            if (on) {
                if (multicastLock == null) {
                    val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return
                    multicastLock = runCatching { wifi.createMulticastLock("sendctrl-discovery").apply { setReferenceCounted(false); acquire() } }.getOrNull()
                }
            } else {
                runCatching { multicastLock?.release() }
                multicastLock = null
            }
        }
    }

    fun refreshAddresses() {
        _addresses.value = Ifaces.ipv4(false).map { it.addr }.distinct()
    }

    /**
     * With a VPN as the default network, Android would send LocalSend's packets into the VPN: sockets to devices on
     * the local network are put on the Wi-Fi (or Ethernet) network they're on instead. Without a VPN nothing changes.
     */
    private fun lanNetwork(addr: InetAddress?): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val active = cm.activeNetwork ?: return null
        if (cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true) return null
        @Suppress("DEPRECATION")
        val all = cm.allNetworks
        return all.firstOrNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@firstOrNull false
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return@firstOrNull false
            addr == null || cm.getLinkProperties(n)?.linkAddresses?.any { sameSubnet(it.address, it.prefixLength, addr) } == true
        }
    }

    private fun installSocketHooks() {
        NetHooks.bindSocket = { socket, addr -> lanNetwork(addr)?.let { runCatching { it.bindSocket(socket) } } }
        NetHooks.bindDatagram = { socket -> lanNetwork(null)?.let { runCatching { it.bindSocket(socket) } } }
    }

    private fun watchNetwork() {
        installSocketHooks()
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var last: List<String> = emptyList()
                private fun changed() {
                    refreshAddresses()
                    if (_addresses.value != last) {
                        last = _addresses.value
                        engine?.networkChanged()
                    }
                }
                override fun onAvailable(network: Network) = changed()
                override fun onLost(network: Network) = changed()
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = changed()
            })
        }
    }
}

/** Whether [addr] is in the network [base]/[prefix] (IPv4 or IPv6). */
fun sameSubnet(base: InetAddress, prefix: Int, addr: InetAddress): Boolean {
    val a = base.address
    val b = addr.address
    if (a.size != b.size || prefix < 0 || prefix > a.size * 8) return false
    var bits = prefix
    for (i in a.indices) {
        if (bits <= 0) return true
        val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
        if ((a[i].toInt() and mask) != (b[i].toInt() and mask)) return false
        bits -= 8
    }
    return true
}
