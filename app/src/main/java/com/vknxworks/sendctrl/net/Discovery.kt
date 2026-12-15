package com.vknxworks.sendctrl.net

import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Multicast UDP, as LocalSend does it: we announce ourselves to 224.0.0.167:53317 (three times, the official
 * burst); a device that hears an announcement answers with an HTTP register request to the announcer, or, if that
 * fails, with a multicast message of its own (announce: false).
 */
class Multicast internal constructor(private val e: Engine) {
    private val group: InetAddress = InetAddress.getByName(e.config.group)
    private val port = e.config.multicastPort
    // Careful: inside apply {} a bare `port` would be MulticastSocket.getPort() (-1, not connected).
    private val socket = MulticastSocket(null as java.net.SocketAddress?).apply {
        reuseAddress = true
        bind(InetSocketAddress(this@Multicast.port))
        timeToLive = 1
        runCatching { setOption(java.net.StandardSocketOptions.IP_MULTICAST_LOOP, true) }
    }
    private val joined = HashSet<NetworkInterface>()
    @Volatile private var closed = false

    init {
        require(group.isMulticastAddress) { "not a multicast address" }
        // On Android with a VPN, the socket must belong to the Wi-Fi network, or the system routes it into the VPN.
        NetHooks.bindDatagram?.invoke(socket)
        rejoin()
        if (joined.isEmpty()) {
            socket.close()
            throw java.io.IOException("no network for multicast")
        }
        Thread({ receiveLoop() }, "sendctrl-multicast").apply { isDaemon = true }.start()
    }

    private fun interfaces(): List<NetworkInterface> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { ni ->
            runCatching { ni.isUp && !ni.isLoopback && ni.supportsMulticast() }.getOrDefault(false) &&
                Ifaces.usable(ni.name) &&
                ni.inetAddresses.toList().any { it is Inet4Address }
        }
    }.getOrDefault(emptyList())

    /** Joins the group on interfaces that came up since (Wi-Fi reconnected, hotspot started). */
    @Synchronized
    fun rejoin() {
        for (ni in interfaces()) {
            if (ni in joined) continue
            try {
                socket.joinGroup(InetSocketAddress(group, port), ni)
                joined.add(ni)
            } catch (ex: Exception) {
                // Already joined there, or the interface can't do multicast.
                if (ex.message?.contains("in use", ignoreCase = true) == true) joined.add(ni)
            }
        }
    }

    private fun receiveLoop() {
        val buf = ByteArray(65536)
        var errors = 0
        while (!closed) {
            val p = DatagramPacket(buf, buf.size)
            try {
                socket.receive(p)
                errors = 0
            } catch (ex: Exception) {
                if (closed) return
                if (++errors > 20) return
                Thread.sleep(100)
                continue
            }
            val ip = (p.address as? Inet4Address)?.hostAddress ?: continue
            handle(String(p.data, p.offset, p.length, Charsets.UTF_8), ip)
        }
    }

    /** One datagram from [ip]. */
    internal fun handle(text: String, ip: String) = Discovery.handleAnnouncement(e, text, ip) { send(it) }

    /** Sends one datagram to the group on every joined interface. */
    @Synchronized
    fun send(info: InfoDto) {
        val payload = Dto.json.encodeToString(InfoDto.serializer(), info).toByteArray()
        for (ni in joined.toList()) {
            try {
                socket.networkInterface = ni
                socket.send(DatagramPacket(payload, payload.size, group, port))
            } catch (_: Exception) {
            }
        }
    }

    fun close() {
        closed = true
        runCatching { socket.close() }
    }
}

object Discovery {
    /**
     * An announcement or answer heard over multicast: the device is added, and when it asks for an answer (and we
     * receive), we register with it over HTTP, or answer over multicast when that fails.
     */
    internal fun handleAnnouncement(e: Engine, text: String, ip: String, answer: (InfoDto) -> Unit) {
        val info = runCatching { Dto.json.decodeFromString(InfoDto.serializer(), text) }.getOrNull() ?: return
        if (info.fingerprint.isEmpty() || info.fingerprint == e.fingerprint) return
        val d = Device.fromInfo(info, ip, info.fingerprint)
        e.addDevice(d)
        if (info.wantsAnswer() && e.config.receive) {
            e.pool.execute {
                try {
                    register(e, d.ip, d.port, d.https, if (d.https) d.fingerprint else null)
                } catch (_: Exception) {
                    // The HTTP answer failed: answer over multicast.
                    answer(e.info(false))
                }
            }
        }
    }

    /** The official burst: after 100 ms, 500 ms and 2 s, so a lost datagram doesn't hide us. */
    internal fun announceBurst(e: Engine) {
        for (ms in longArrayOf(100, 500, 2000)) {
            Thread.sleep(ms)
            val m = e.multicast ?: return
            m.send(e.info(true))
        }
    }

    private fun hostUrl(host: String) = if (host.contains(':')) "[$host]" else host

    /**
     * POST /register to host:port and add the device that answers. With HTTPS its fingerprint is its certificate's;
     * [expected] pins it. Blocking.
     */
    fun register(e: Engine, host: String, port: Int, https: Boolean, expected: String?): Device {
        val t = maxOf(e.config.timeoutMs, 300L).toInt()
        val scheme = if (https) "https" else "http"
        val base = "$scheme://${hostUrl(host)}:$port/api/localsend"
        val reg = Dto.json.encodeToString(InfoDto.serializer(), e.info().copy(announce = null, announcement = null))
        val res = HttpCall(e.identity, expected, connectTimeoutMs = t, readTimeoutMs = t * 4).execute("POST", "$base/v2/register", Body.bytes(reg.toByteArray(), "application/json"))
        val info: InfoDto
        val fp: String
        if (res.ok) {
            info = Dto.json.decodeFromString(InfoDto.serializer(), res.text())
            fp = (if (https) res.peerFingerprint else null) ?: info.fingerprint
        } else if (res.status == 404) {
            // Protocol v1 (very old apps): GET /info.
            val r = HttpCall(e.identity, expected, connectTimeoutMs = t, readTimeoutMs = t * 4).execute("GET", "$base/v1/info?fingerprint=${Http.enc(e.fingerprint)}")
            if (!r.ok) throw HttpException("info: ${r.status}")
            info = Dto.json.decodeFromString(InfoDto.serializer(), r.text()).copy(version = "1.0")
            fp = ((if (https) r.peerFingerprint else null) ?: info.fingerprint).ifEmpty { "ip:$host:$port" }
        } else {
            throw HttpException("register: ${res.status}")
        }
        if (fp == e.fingerprint) throw HttpException("that's this device")
        val d = Device.fromInfo(info.copy(port = port, protocol = scheme), host, fp)
        e.addDevice(d)
        return d
    }

    /** The subnet scan (HTTP discovery), 50 addresses at a time. */
    fun scan(e: Engine) {
        val c = e.config
        val targets = if (c.loopbackOnly) {
            listOf("127.0.0.1" to (c.testPeerPort ?: c.port))
        } else {
            Ifaces.ipv4(false).flatMap(Ifaces::scanTargets).distinct().map { it to c.port }
        }
        val pool = Executors.newFixedThreadPool(50) { r -> Thread(r, "sendctrl-scan").apply { isDaemon = true } }
        try {
            targets.forEach { (host, port) -> pool.execute { runCatching { register(e, host, port, c.https, null) } } }
            pool.shutdown()
            pool.awaitTermination(2, TimeUnit.MINUTES)
        } finally {
            pool.shutdownNow()
        }
    }
}
