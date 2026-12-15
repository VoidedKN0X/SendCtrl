package com.vknxworks.sendctrl.net

import java.util.concurrent.CompletableFuture

enum class DeviceType(val key: String) {
    MOBILE("mobile"),
    DESKTOP("desktop"),
    WEB("web"),
    HEADLESS("headless"),
    SERVER("server"),
    ;

    companion object {
        /** Unknown values count as desktop, as in the official apps. */
        fun parse(s: String?): DeviceType = entries.firstOrNull { it.key == s?.lowercase() } ?: DESKTOP
    }
}

/** Another LocalSend device on the network. */
data class Device(
    val fingerprint: String,
    val alias: String,
    val version: String,
    val model: String?,
    val kind: DeviceType,
    val ip: String,
    val port: Int,
    val https: Boolean,
    val download: Boolean,
) {
    val isV1: Boolean get() = version.startsWith("1.")

    companion object {
        fun fromInfo(info: InfoDto, ip: String, fingerprint: String) = Device(
            fingerprint = fingerprint,
            alias = info.alias.ifBlank { ip },
            version = info.version,
            model = info.deviceModel?.takeIf { it.isNotBlank() },
            kind = DeviceType.parse(info.deviceType),
            ip = ip,
            port = info.port ?: DEFAULT_PORT,
            // v1 had no HTTPS; v2 without a protocol field means the default, https.
            https = info.protocol?.let { it == "https" } ?: !info.isV1(),
            download = info.download ?: false,
        )
    }
}

const val DEFAULT_PORT = 53317
const val DEFAULT_GROUP = "224.0.0.167"

enum class QuickSave(val key: String) {
    OFF("off"),
    FAVORITES("favorites"),
    ON("on"),
    ;

    companion object {
        fun parse(s: String?): QuickSave = entries.firstOrNull { it.key == s } ?: OFF
    }
}

/** What the engine needs from the settings. */
data class Config(
    val alias: String,
    val model: String?,
    val kind: DeviceType = DeviceType.MOBILE,
    val port: Int = DEFAULT_PORT,
    val https: Boolean = true,
    val group: String = DEFAULT_GROUP,
    val multicastPort: Int = DEFAULT_PORT,
    /** The PIN senders must give; null: none. */
    val pin: String? = null,
    val quickSave: QuickSave = QuickSave.OFF,
    val favorites: Set<String> = emptySet(),
    val verifyChecksums: Boolean = true,
    val createChecksums: Boolean = false,
    val saveHistory: Boolean = true,
    val timeoutMs: Long = 500,
    /** The server is on: others can find you and send to you. */
    val receive: Boolean = true,
    /** Listen on 127.0.0.1 only and skip multicast (tests). */
    val loopbackOnly: Boolean = false,
    /** Tests: the port the subnet scan probes on 127.0.0.1. */
    val testPeerPort: Int? = null,
)

enum class FileState { WAITING, RUNNING, DONE, FAILED, SKIPPED }

enum class TransferState {
    /** Waiting for the receiver to accept (sending), or for you to (receiving). */
    WAITING,
    RUNNING,
    FINISHED,
    DECLINED,
    /** Cancelled by you. */
    CANCELLED,
    /** Cancelled by the other device. */
    CANCELLED_BY_PEER,
    FAILED,
    ;

    val ended: Boolean get() = this != WAITING && this != RUNNING
}

data class TFile(
    val id: String,
    val name: String,
    val size: Long,
    val mime: String,
    val done: Long = 0,
    val state: FileState = FileState.WAITING,
    /** Where a received file was saved (a content URI on Android, a path in tests). */
    val saved: String? = null,
)

/** A transfer in either direction, as the progress screen shows it. */
data class Transfer(
    val id: String,
    val incoming: Boolean,
    val peer: Device,
    val files: List<TFile>,
    val state: TransferState,
    val error: String? = null,
    /** When it started running (System.currentTimeMillis). */
    val started: Long = System.currentTimeMillis(),
    /** When it ended; 0 while it runs. */
    val ended: Long = 0,
    val message: String? = null,
    /** Where the files go (receiving): null for the usual place. */
    val destination: String? = null,
) {
    val total: Long get() = files.filter { it.state != FileState.SKIPPED }.sumOf { it.size }
    val done: Long get() = files.filter { it.state != FileState.SKIPPED }.sumOf { it.done }
}

/** An incoming request waiting for Accept or Decline. */
data class Request(
    val session: String,
    val sender: Device,
    /** The sender's fingerprint was proven by its certificate (or plain HTTP was used). */
    val verified: Boolean,
    val files: List<FileDto>,
)

/** A browser asking for the files shared by link. */
data class WebRequest(val session: String, val ip: String, val agent: String)

sealed interface Event {
    data class Devices(val list: List<Device>) : Event
    data class Incoming(val request: Request) : Event
    /** The request was withdrawn by the sender or timed out. */
    data class RequestGone(val session: String) : Event
    data class Message(val sender: Device, val text: String) : Event
    data class TransferUpdate(val transfer: Transfer) : Event
    /** A receiver asks for a PIN ([wrong]: the last one was wrong). Complete [reply] with null to give up. */
    data class PinNeeded(val peer: String, val wrong: Boolean, val reply: CompletableFuture<String?>) : Event
    data class Server(val running: Boolean, val error: String?) : Event
    data class Multicast(val ok: Boolean) : Event
    /** A browser asks for the files shared by link. */
    data class Web(val request: WebRequest) : Event
    /** Browsers came or went. */
    data object WebShare : Event
    data class Scanning(val on: Boolean) : Event
}

/** The answer to a request: the file IDs to receive (empty = decline), and where to (null: the usual place). */
data class Decision(val accept: Set<String>, val destination: String? = null)
