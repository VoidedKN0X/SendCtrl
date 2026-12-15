package com.vknxworks.sendctrl.net

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The LocalSend protocol's JSON messages (protocol v2.2, github.com/localsend/protocol), plus the few v1 fields
 * that older apps still send or expect. The same shapes as SendCtrl for Linux (`net/dto.rs`).
 */
object Dto {
    /** The protocol version this app implements (major.minor). */
    const val PROTOCOL_VERSION = "2.2"

    /** Longest text shown as a message (the official apps' limit); longer text arrives as a .txt file. */
    const val MAX_MESSAGE_BYTES = 16 * 1024

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
        coerceInputValues = true
        isLenient = true
    }

    /** The text of a message request: one text file whose content is already in the preview. */
    fun messageOf(files: Map<String, FileDto>): String? {
        if (files.size != 1) return null
        val f = files.values.first()
        if (!f.isText() || f.size > MAX_MESSAGE_BYTES) return null
        return f.preview?.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_MESSAGE_BYTES }
    }

    /** v1's file categories, for sending to a v1 device. */
    fun v1FileType(mime: String): String = when {
        mime.startsWith("image/") -> "image"
        mime.startsWith("video/") -> "video"
        mime == "application/pdf" -> "pdf"
        mime.startsWith("text/") -> "text"
        else -> "other"
    }
}

/**
 * Who a device says it is: the multicast announcement, the register request and response, and the `info` part of
 * prepare-upload all use this shape (fields that don't apply are left out).
 */
@Serializable
data class InfoDto(
    @EncodeDefault val alias: String = "",
    /** Missing in protocol v1. */
    val version: String = "1.0",
    val deviceModel: String? = null,
    val deviceType: String? = null,
    /** Ignored in HTTPS mode, where the certificate is the fingerprint. */
    @EncodeDefault val fingerprint: String = "",
    val port: Int? = null,
    /** "http" or "https". */
    val protocol: String? = null,
    val download: Boolean? = null,
    /** Multicast only: true for an announcement that asks for an answer. */
    val announce: Boolean? = null,
    /** Protocol v1's name for [announce], still sent for old apps. */
    val announcement: Boolean? = null,
) {
    fun wantsAnswer(): Boolean = announce == true || announcement == true
    fun isV1(): Boolean = version.startsWith("1.")
}

@Serializable
data class FileMetadata(val modified: String? = null, val accessed: String? = null)

@Serializable
data class FileDto(
    val id: String,
    val fileName: String,
    val size: Long,
    /** A MIME type in v2 ("image/jpeg"), a category in v1 ("image"). */
    @EncodeDefault val fileType: String = "",
    val sha256: String? = null,
    /** For a text message, the text itself. */
    val preview: String? = null,
    val metadata: FileMetadata? = null,
) {
    fun isText(): Boolean = fileType == "text" || fileType.startsWith("text/")
}

@Serializable
data class PrepareUploadRequest(val info: InfoDto, val files: Map<String, FileDto>)

@Serializable
data class PrepareUploadResponse(val sessionId: String, val files: Map<String, String>)

@Serializable
data class PrepareDownloadResponse(val info: InfoDto, val sessionId: String, val files: Map<String, FileDto>)
