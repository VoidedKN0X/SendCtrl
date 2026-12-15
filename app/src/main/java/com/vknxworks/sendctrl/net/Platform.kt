package com.vknxworks.sendctrl.net

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A file being received: write to [output], then [commit] (keep it) or [abort] (remove what was written). */
interface IncomingFile {
    val output: OutputStream

    /** Finishes the file and returns where it is (a content URI on Android). */
    fun commit(): String
    fun abort()
}

/** Where received files go: MediaStore or a picked folder on Android, a directory in tests. */
fun interface Storage {
    /**
     * Starts the file [relative] ("Folder/sub/name.ext", already made safe by [Names.safeRelative]) in [destination]
     * (null: the usual place). A name that's taken gets " (1)", " (2)", ….
     */
    fun create(destination: String?, relative: String, mime: String, modified: Instant?): IncomingFile
}

/** The receive history (written by the engine, also in the background). */
interface HistorySink {
    fun addFile(sender: String, saved: String, name: String, size: Long, mime: String)
    fun addMessage(sender: String, text: String)
}

/** One thing to send: a file (its name may hold a folder path, "Photos/2024/a.jpg") or a text. */
class Item(
    val name: String,
    val size: Long,
    val mime: String,
    /** A text's bytes; null for a file. */
    val bytes: ByteArray? = null,
    /** Opens a file's content. */
    val open: (() -> InputStream)? = null,
    val preview: String? = null,
    /** ISO 8601, UTC. */
    val modified: String? = null,
    /** Where it came from (a content URI), for the selection screen. */
    val uri: String? = null,
) {
    val isText: Boolean get() = bytes != null

    fun stream(): InputStream = bytes?.inputStream() ?: open?.invoke() ?: throw java.io.IOException("nothing to read")

    companion object {
        /** A text: a message when it's short (the official limit), else a .txt file. */
        fun text(text: String): Item {
            val b = text.toByteArray(Charsets.UTF_8)
            return Item(
                name = "${java.util.UUID.randomUUID()}.txt",
                size = b.size.toLong(),
                mime = "text/plain",
                bytes = b,
                preview = text.takeIf { b.size <= Dto.MAX_MESSAGE_BYTES },
            )
        }

        /** A file on disk (tests, and the Linux-like folder walk). */
        fun file(f: File, name: String = f.name, mime: String = "application/octet-stream"): Item =
            Item(name, f.length(), mime, open = { f.inputStream() }, modified = Names.iso(f.lastModified()))

        /** Files and folders (with everything in them, "Folder/sub/file" names). */
        fun fromPaths(paths: List<File>, mime: (File) -> String = { "application/octet-stream" }): List<Item> {
            val out = ArrayList<Item>()
            fun walk(dir: File, prefix: String, depth: Int) {
                if (depth > 32) return
                for (f in dir.listFiles()?.sortedBy { it.name } ?: return) {
                    val name = "$prefix/${f.name}"
                    if (f.isDirectory) walk(f, name, depth + 1) else if (f.isFile) out.add(file(f, name, mime(f)))
                }
            }
            for (p in paths) {
                if (p.isDirectory) walk(p, p.name, 0) else if (p.isFile) out.add(file(p, p.name, mime(p)))
            }
            return out
        }
    }
}

/** The phone's IPv4 addresses, for the scan, the Receive tab and Share via link. */
data class Iface(val name: String, val addr: String, val prefix: Int)

object Ifaces {
    /** IPv4 addresses of interfaces that are up, without cellular data. Loopback only when [loopback]. */
    fun ipv4(loopback: Boolean): List<Iface> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { ni ->
            runCatching { ni.isUp }.getOrDefault(false) && ni.isLoopback == loopback && (loopback || usable(ni.name))
        }.flatMap { ni ->
            ni.interfaceAddresses.filter { it.address is Inet4Address }
                .filter { !loopback || it.address.hostAddress == "127.0.0.1" }
                .map { Iface(ni.name, it.address.hostAddress ?: "", it.networkPrefixLength.toInt()) }
        }.sortedWith(compareBy({ !it.name.startsWith("wlan") }, { it.name }))
    }.getOrDefault(emptyList())

    /** Cellular data (rmnet, qmapmux, wwan, ccmni, …) is no place for LocalSend; Wi-Fi, hotspot, Ethernet and USB are. */
    private val cellular = listOf("rmnet", "qmapmux", "qmimux", "wwan", "ccmni", "ipa", "dummy", "v4-rmnet", "clat")

    fun usable(name: String): Boolean = cellular.none { name.startsWith(it) }

    /** The addresses to try in a subnet scan of [iface]: its /24 (as LocalSend does), without itself. */
    fun scanTargets(iface: Iface): List<String> {
        val o = iface.addr.split('.')
        if (o.size != 4) return emptyList()
        return (1..254).map { "${o[0]}.${o[1]}.${o[2]}.$it" }.filter { it != iface.addr }
    }
}

object Names {
    /** Keeps a file's name inside the destination: no absolute paths, no "..", no empty parts. */
    fun safeRelative(name: String): String {
        val parts = name.split('/', '\\').map { it.trim().replace("\u0000", "") }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .map { p -> var s = p; while (s.toByteArray(Charsets.UTF_8).size > 255) s = s.dropLast(1); s }
        return if (parts.isEmpty()) "file" else parts.joinToString("/")
    }

    /** "name.ext", then "name (1).ext", "name (2).ext", … until [taken] says no. */
    fun unique(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val stem = name.substring(0, dot)
        val ext = name.substring(dot)
        var n = 1
        while (true) {
            val c = "$stem ($n)$ext"
            if (!taken(c)) return c
            n++
        }
    }

    /** A file time from the protocol's ISO 8601 (with or without an offset); null when it can't be read. */
    fun parseTime(iso: String?): Instant? {
        if (iso.isNullOrBlank()) return null
        val t = runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(iso) }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC) }.getOrNull()
        return t?.takeIf { it.epochSecond > 0 }
    }

    fun iso(millis: Long): String? = if (millis <= 0) null else DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(millis / 1000))

    /** The last part of a path, for showing. */
    fun base(name: String): String = name.substringAfterLast('/').ifEmpty { name }
}

/** Saves into a directory (tests, and anything with a real file system). */
class DirStorage(private val root: File) : Storage {
    override fun create(destination: String?, relative: String, mime: String, modified: Instant?): IncomingFile {
        val base = destination?.let(::File) ?: root
        val target = File(base, relative)
        val dir = target.parentFile ?: base
        dir.mkdirs()
        val part = File(dir, ".${java.util.UUID.randomUUID().toString().replace("-", "")}.sendctrl-part")
        val out = part.outputStream()
        return object : IncomingFile {
            override val output = out
            override fun commit(): String {
                out.close()
                val final = File(dir, Names.unique(target.name) { File(dir, it).exists() })
                if (!part.renameTo(final)) {
                    part.delete()
                    throw java.io.IOException("rename failed")
                }
                modified?.let { final.setLastModified(it.toEpochMilli()) }
                return final.path
            }
            override fun abort() {
                runCatching { out.close() }
                part.delete()
            }
        }
    }
}
