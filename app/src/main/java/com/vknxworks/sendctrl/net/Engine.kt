package com.vknxworks.sendctrl.net

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The LocalSend engine: the HTTP(S) server that receives, multicast discovery, and sending. It runs on its own
 * threads and tells the app what happens through [Event]s, so it works the same with the screen open or in the
 * background service. A port of SendCtrl for Linux's `net` module, with the same rules.
 */
class Engine(
    config: Config,
    val identity: Identity,
    /** The fingerprint sent in plain HTTP mode (random, kept between starts). */
    val httpToken: String,
    internal val storage: Storage,
    internal val history: HistorySink?,
    private val listener: (Event) -> Unit,
) {
    @Volatile private var cfg: Config = config
    internal val lock = Any()
    internal val pool: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "sendctrl-engine").apply { isDaemon = true } }

    private val devicesMap = ConcurrentHashMap<String, Device>()
    internal var session: Session? = null
    internal val decisions = ConcurrentHashMap<String, CompletableFuture<Decision>>()
    internal val pinAttempts = ConcurrentHashMap<String, Int>()
    internal val sends = ConcurrentHashMap<String, Sending>()
    internal var web: WebShareState? = null

    private var server: HttpServer? = null
    internal var multicast: Multicast? = null
    private var running: List<Any?>? = null
    @Volatile var serverError: String? = null
        private set
    @Volatile var serverRunning = false
        private set
    @Volatile var multicastOk = false
        private set
    /** Why multicast isn't working, when it isn't. */
    @Volatile var multicastError: String? = null
        private set
    /** The port actually listened on (the configured one, or a free one in tests that ask for port 0). */
    @Volatile var boundPort: Int = config.port
        private set

    val config: Config get() = cfg

    /** Starts listening and announcing (or applies new settings). */
    fun start() = pool.execute { apply() }

    /** New settings: restarts the server and multicast when the port, protocol or group changed. */
    fun setConfig(c: Config) {
        cfg = c
        pool.execute { apply() }
    }

    @Synchronized
    private fun apply() {
        val c = cfg
        val sharing = webSharing
        val listen = c.receive || sharing
        val key = listOf(c.port, servingHttps, listen, c.group, c.multicastPort, c.loopbackOnly)
        if (key == running) return
        running = key
        server?.close()
        server = null
        multicast?.close()
        multicast = null
        // Let the old sockets go before binding the port again.
        Thread.sleep(150)
        if (listen) {
            try {
                val s = HttpServer(c.port, c.loopbackOnly, if (servingHttps) Tls.context(identity, null) else null) { route(it) }
                server = s
                boundPort = s.port
                serverRunning = true
                serverError = null
                emit(Event.Server(true, null))
            } catch (e: Exception) {
                serverRunning = false
                serverError = e.message ?: e.javaClass.simpleName
                emit(Event.Server(false, serverError))
            }
        } else {
            serverRunning = false
            serverError = null
            emit(Event.Server(false, null))
        }
        if (c.loopbackOnly) {
            multicastOk = false
            emit(Event.Multicast(false))
            return
        }
        try {
            multicast = Multicast(this)
            multicastOk = true
            emit(Event.Multicast(true))
            announce()
        } catch (e: Exception) {
            multicastOk = false
            multicastError = e.toString()
            emit(Event.Multicast(false))
        }
    }

    /** HTTPS, unless it's off or a link share needs plain HTTP for browsers. */
    val servingHttps: Boolean get() = cfg.https && !webSharing

    /** Restarts the server (link sharing switched the protocol). */
    internal fun restart() = pool.execute { apply() }

    internal fun emit(e: Event) {
        runCatching { listener(e) }
    }

    /** This device's fingerprint as other devices see it. */
    val fingerprint: String get() = if (servingHttps) identity.fingerprint else httpToken

    /** The register/announce body describing this device. */
    fun info(announce: Boolean? = null): InfoDto {
        val c = cfg
        return InfoDto(
            alias = c.alias,
            version = Dto.PROTOCOL_VERSION,
            deviceModel = c.model,
            deviceType = c.kind.key,
            fingerprint = fingerprint,
            port = boundPort,
            protocol = if (servingHttps) "https" else "http",
            download = webSharing,
            announce = announce,
            announcement = announce,
        )
    }

    /** The info/register response: who we are, without port and protocol. */
    internal fun infoBody(): InfoDto = info().copy(port = null, protocol = null)

    val devices: List<Device>
        get() = devicesMap.values.sortedWith(compareBy<Device> { it.alias.lowercase() }.thenBy { it.ip })

    internal fun addDevice(d: Device) {
        if (d.fingerprint == fingerprint || d.fingerprint.isEmpty()) return
        val old = devicesMap.put(d.fingerprint, d)
        val same = old != null && old.alias == d.alias && old.ip == d.ip && old.port == d.port && old.https == d.https && old.model == d.model && old.kind == d.kind
        if (!same) emit(Event.Devices(devices))
    }

    /** Refresh: forget the list and announce again (multicast only, as the official apps do). */
    fun refresh() {
        devicesMap.clear()
        emit(Event.Devices(emptyList()))
        multicast?.rejoin()
        announce()
    }

    fun announce() {
        pool.execute { Discovery.announceBurst(this) }
    }

    /** The HTTP fallback: asks every address in the phone's subnets. Only when you tap it. */
    fun scan() {
        pool.execute {
            emit(Event.Scanning(true))
            try {
                Discovery.scan(this)
            } finally {
                emit(Event.Scanning(false))
            }
        }
    }

    /** Adds a device by address (Send > by address). Tries the own protocol, then the other. Blocking. */
    fun probe(host: String, port: Int): Device {
        val https = cfg.https
        return try {
            Discovery.register(this, host, port, https, null)
        } catch (e: Exception) {
            Discovery.register(this, host, port, !https, null)
        }
    }

    fun decide(session: String, d: Decision) {
        decisions.remove(session)?.complete(d)
    }

    /** Stops the transfer [id] (incoming: the current session; outgoing: that send). */
    fun cancel(id: String) {
        sends[id]?.let {
            it.cancel()
            return
        }
        Server.cancelByReceiver(this, id)
    }

    /** Starts sending [items] to [to]; returns the transfer's ID. */
    fun send(to: Device, items: List<Item>): String = Sender.start(this, to, items)

    /** The phone joined or left a network: multicast again on what's there now, and announce. */
    fun networkChanged() {
        pool.execute {
            synchronized(this) {
                if (running == null || cfg.loopbackOnly) return@execute
                multicast?.close()
                multicast = null
                try {
                    multicast = Multicast(this)
                    multicastOk = true
                    emit(Event.Multicast(true))
                    announce()
                } catch (e: Exception) {
                    multicastOk = false
                    emit(Event.Multicast(false))
                }
            }
        }
    }

    /** Stops listening. */
    fun shutdown() {
        synchronized(this) {
            running = null
            server?.close()
            server = null
            multicast?.close()
            multicast = null
            serverRunning = false
        }
        sends.values.forEach { it.cancel() }
        Server.cancelByReceiver(this, session?.id ?: "")
        emit(Event.Server(false, null))
    }

    /** Stops everything for good (tests). */
    fun close() {
        shutdown()
        pool.shutdownNow()
    }

    internal fun route(req: HttpRequest): HttpResponse = Server.route(this, req)

    // ---------- Share via link ----------

    val webSharing: Boolean get() = synchronized(lock) { web != null }

    /** Starts sharing [items] by link; the server switches to plain HTTP until [stopWebShare]. */
    fun startWebShare(items: List<Item>, autoAccept: Boolean) {
        synchronized(lock) {
            web = WebShareState(items.associateBy { java.util.UUID.randomUUID().toString() }, autoAccept)
        }
        restart()
    }

    fun stopWebShare() {
        val w = synchronized(lock) { web.also { web = null } }
        w?.pending?.values?.forEach { it.complete(false) }
        restart()
    }

    fun setWebAutoAccept(on: Boolean) {
        synchronized(lock) { web?.autoAccept = on }
    }

    /** Lets the browser [session] download (or not). */
    fun decideWeb(session: String, accept: Boolean) {
        val f = synchronized(lock) { web?.pending?.remove(session) }
        f?.complete(accept)
    }

    /** Browsers that were accepted. */
    val webClients: List<String>
        get() = synchronized(lock) { web?.sessions?.values?.filter { it.second }?.map { it.first }?.distinct().orEmpty() }

    /** A transfer as it is now, for screens opened later. */
    fun transfer(id: String): Transfer? = synchronized(lock) {
        session?.takeIf { it.id == id }?.transfer ?: sends[id]?.transfer
    }
}

internal class WebShareState(val items: Map<String, Item>, @Volatile var autoAccept: Boolean) {
    /** Browser sessions: id → (address, accepted). */
    val sessions = HashMap<String, Pair<String, Boolean>>()
    val pending = HashMap<String, CompletableFuture<Boolean>>()
}
