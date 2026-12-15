package com.vknxworks.sendctrl.data.settings

import com.vknxworks.sendctrl.net.QuickSave
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * A SendCtrl settings file. Its fields have the names of SendCtrl for Linux's settings.json, so a file from here
 * works as a settings.json there, and a Linux settings.json restores here. Never the PINs, keys, the device
 * certificate, the history or the destination folder (folder permissions belong to this phone). Every field is
 * optional, so files from older or newer versions restore what they can. Privacy settings only get stricter.
 */
@Serializable
data class SettingsBackup(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val appVersion: String? = null,
    val createdAt: String? = null,
    val alias: String? = null,
    @SerialName("device_model") val deviceModel: String? = null,
    @SerialName("device_type") val deviceType: String? = null,
    val port: Int? = null,
    /** Restoring can only turn encryption on, never off. */
    val https: Boolean? = null,
    @SerialName("multicast_group") val multicastGroup: String? = null,
    @SerialName("discovery_timeout_ms") val discoveryTimeoutMs: Long? = null,
    val receive: Boolean? = null,
    /** Restoring can only make it ask more (on → favourites → off), never less. */
    @SerialName("quick_save") val quickSave: String? = null,
    @SerialName("save_history") val saveHistory: Boolean? = null,
    @SerialName("verify_checksums") val verifyChecksums: Boolean? = null,
    @SerialName("auto_finish") val autoFinish: Boolean? = null,
    @SerialName("create_checksums") val createChecksums: Boolean? = null,
    @SerialName("send_mode") val sendMode: String? = null,
    val favorites: List<Favorite>? = null,
    @SerialName("web_auto_accept") val webAutoAccept: Boolean? = null,
    val background: Boolean? = null,
    @SerialName("share_menu") val shareMenu: Boolean? = null,
    /** Restoring can only make it sooner. */
    @SerialName("lock_timeout") val lockTimeout: String? = null,
    /** Restoring can only turn these on, never off. */
    @SerialName("hide_screenshots") val hideScreenshots: Boolean? = null,
    @SerialName("hide_recents") val hideRecents: Boolean? = null,
    @SerialName("system_accent") val wallpaperColour: Boolean? = null,
    @SerialName("reduce_transparency") val reduceTransparency: Boolean? = null,
) {
    companion object {
        const val FORMAT = "sendctrl-settings"
        const val VERSION = 1
    }
}

class BackupFormatException(val newer: Boolean) : Exception()

object SettingsBackups {
    const val MAX_BYTES = 256 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    fun from(s: AppSettings, wallpaperColour: Boolean, reduceTransparency: Boolean, appVersion: String, now: String) = SettingsBackup(
        appVersion = appVersion,
        createdAt = now,
        alias = s.alias,
        deviceModel = s.deviceModel,
        deviceType = s.deviceType,
        port = s.port,
        https = s.https,
        multicastGroup = s.multicastGroup,
        discoveryTimeoutMs = s.discoveryTimeoutMs,
        receive = s.receive,
        quickSave = s.quickSave.key,
        saveHistory = s.saveHistory,
        verifyChecksums = s.verifyChecksums,
        autoFinish = s.autoFinish,
        createChecksums = s.createChecksums,
        sendMode = s.sendMode.key,
        favorites = s.favorites,
        webAutoAccept = s.webAutoAccept,
        background = s.background,
        shareMenu = s.shareMenu,
        lockTimeout = s.lockTimeout.name,
        hideScreenshots = s.hideScreenshots,
        hideRecents = s.hideRecents,
        wallpaperColour = wallpaperColour,
        reduceTransparency = reduceTransparency,
    )

    fun export(b: SettingsBackup): String = json.encodeToString(SettingsBackup.serializer(), b)

    fun parse(text: String): SettingsBackup {
        // The format has to be in the file itself, not just the default of a missing field; a Linux settings.json
        // (no format, but its own fields) counts too.
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: throw BackupFormatException(newer = false)
        val format = runCatching { obj["format"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        val linux = format == null && "quick_save" in obj && "http_token" in obj
        if (format != SettingsBackup.FORMAT && !linux) throw BackupFormatException(newer = false)
        val b = runCatching { json.decodeFromString(SettingsBackup.serializer(), text) }.getOrNull()
            ?: throw BackupFormatException(newer = false)
        return check(b)
    }

    fun check(b: SettingsBackup): SettingsBackup {
        if (b.format != SettingsBackup.FORMAT) throw BackupFormatException(newer = false)
        if (b.version > SettingsBackup.VERSION) throw BackupFormatException(newer = true)
        return b
    }

    private fun validGroup(g: String?): String? = g?.trim()?.takeIf { s ->
        val p = s.split('.').mapNotNull { it.toIntOrNull() }
        p.size == 4 && p.all { it in 0..255 } && p[0] in 224..239
    }

    /**
     * [b] applied to [cur]: everything else is replaced (anything unknown stays as it is); privacy only gets
     * stricter: the file can turn encryption on, make Quick save ask more, make "Lock again" sooner and turn the
     * hide switches on, never the other way round.
     */
    fun apply(b: SettingsBackup, cur: AppSettings): AppSettings {
        val lock = LockTimeout.entries.firstOrNull { it.name == b.lockTimeout }
        val qs = b.quickSave?.let { k -> QuickSave.entries.firstOrNull { it.key == k } }
        return cur.copy(
            alias = b.alias?.trim()?.takeIf { it.isNotEmpty() }?.take(64) ?: cur.alias,
            deviceModel = b.deviceModel?.trim()?.take(64) ?: cur.deviceModel,
            deviceType = b.deviceType?.takeIf { it in DEVICE_TYPES } ?: cur.deviceType,
            port = b.port?.takeIf { it in 1024..65535 } ?: cur.port,
            https = cur.https || b.https == true,
            multicastGroup = validGroup(b.multicastGroup) ?: cur.multicastGroup,
            discoveryTimeoutMs = b.discoveryTimeoutMs?.takeIf { it in DISCOVERY_TIMEOUTS } ?: cur.discoveryTimeoutMs,
            receive = b.receive ?: cur.receive,
            quickSave = if (qs != null && qs.ordinal < cur.quickSave.ordinal) qs else cur.quickSave,
            saveHistory = b.saveHistory ?: cur.saveHistory,
            verifyChecksums = b.verifyChecksums ?: cur.verifyChecksums,
            autoFinish = b.autoFinish ?: cur.autoFinish,
            createChecksums = b.createChecksums ?: cur.createChecksums,
            sendMode = SendMode.entries.firstOrNull { it.key == b.sendMode } ?: cur.sendMode,
            favorites = b.favorites?.filter { it.fingerprint.isNotBlank() }?.distinctBy { it.fingerprint } ?: cur.favorites,
            webAutoAccept = b.webAutoAccept ?: cur.webAutoAccept,
            background = b.background ?: cur.background,
            shareMenu = b.shareMenu ?: cur.shareMenu,
            lockTimeout = if (lock != null && lock.ordinal <= cur.lockTimeout.ordinal) lock else cur.lockTimeout,
            hideScreenshots = cur.hideScreenshots || b.hideScreenshots == true,
            hideRecents = cur.hideRecents || b.hideRecents == true,
        )
    }
}
