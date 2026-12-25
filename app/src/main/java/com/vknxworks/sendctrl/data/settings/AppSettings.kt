package com.vknxworks.sendctrl.data.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vknxworks.sendctrl.R
import com.vknxworks.sendctrl.net.DEFAULT_GROUP
import com.vknxworks.sendctrl.net.DEFAULT_PORT
import com.vknxworks.sendctrl.net.QuickSave
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = "sendctrl")

/** How long SendCtrl can be in the background before the app lock asks again (-1: only after a restart). */
enum class LockTimeout(@StringRes val label: Int, val millis: Long) {
    IMMEDIATELY(R.string.lock_again_immediately, 0L),
    MINUTE_1(R.string.lock_again_1m, 60_000L),
    MINUTES_5(R.string.lock_again_5m, 5 * 60_000L),
    MINUTES_15(R.string.lock_again_15m, 15 * 60_000L),
    HOUR_1(R.string.lock_again_1h, 60 * 60_000L),
    RESTART(R.string.lock_again_restart, -1L),
}

/** Tap a device to send (single), tick several (multiple), or share by a web address (link). Keys as on Linux. */
enum class SendMode(val key: String) {
    SINGLE("single"),
    MULTIPLE("multiple"),
    LINK("link"),
}

/** The discovery timeouts on offer, in ms (as on Linux). */
val DISCOVERY_TIMEOUTS = listOf(500L, 1000L, 2000L, 5000L)

/** The device types on offer (as on Linux). */
val DEVICE_TYPES = listOf("mobile", "desktop", "web", "headless", "server")

/** A device you starred: requests from it can be accepted by themselves (Quick save: favourites). Same keys as Linux. */
@Serializable
data class Favorite(
    val fingerprint: String = "",
    val alias: String = "",
    val ip: String = "",
    val port: Int = DEFAULT_PORT,
    val https: Boolean = true,
    val kind: String = "",
)

data class AppSettings(
    // This device
    /** The name other devices see; made up (a random "Swift Mango") the first time. */
    val alias: String = "",
    val deviceModel: String = "",
    /** mobile, desktop, web, headless or server. */
    val deviceType: String = "mobile",
    val port: Int = DEFAULT_PORT,
    /** HTTPS with this device's certificate (on in every official app). */
    val https: Boolean = true,
    val multicastGroup: String = DEFAULT_GROUP,
    val discoveryTimeoutMs: Long = 500,
    // Receive
    /** The server is on: others can find you and send to you. */
    val receive: Boolean = true,
    /**
     * "Visible only while Receive is open": others can find and reach this phone only while SendCtrl shows its
     * Receive tab (and while something is being received). Off: whenever SendCtrl runs.
     */
    val visibleOnReceiveOnly: Boolean = false,
    /** The first-start offer to protect receiving with a PIN was shown (never in a backup). */
    val pinOffered: Boolean = false,
    val quickSave: QuickSave = QuickSave.OFF,
    /** Senders must give the receive PIN (kept encrypted, see `Secrets`). */
    val requirePin: Boolean = false,
    /** A folder you picked (a tree URI); empty: Downloads/SendCtrl. */
    val destination: String = "",
    val saveHistory: Boolean = true,
    val verifyChecksums: Boolean = true,
    /** Close the progress screen by itself when everything arrived. */
    val autoFinish: Boolean = false,
    // Send
    val createChecksums: Boolean = false,
    val sendMode: SendMode = SendMode.SINGLE,
    val favorites: List<Favorite> = emptyList(),
    /** Share via link: let every browser download without asking. */
    val webAutoAccept: Boolean = false,
    // Background
    /** Keep receiving with SendCtrl closed (a foreground service), and start with the phone. */
    val background: Boolean = false,
    /** "Send with SendCtrl" in other apps' share menus. */
    val shareMenu: Boolean = true,
    // Privacy
    /** App lock: when it asks again after SendCtrl was in the background. */
    val lockTimeout: LockTimeout = LockTimeout.IMMEDIATELY,
    /** "Hide in screenshots": FLAG_SECURE on the app's windows (screenshots, recordings and the Recents preview). */
    val hideScreenshots: Boolean = false,
    /** "Hide in recent apps": the Recents view shows a blank card. Screenshots still work. */
    val hideRecents: Boolean = false,
    /** The fingerprint sent in plain HTTP mode (random, made once). */
    val httpToken: String = "",
)

private val favoritesJson = Json { ignoreUnknownKeys = true }

fun encodeFavorites(f: List<Favorite>): String = favoritesJson.encodeToString(ListSerializer(Favorite.serializer()), f)
fun decodeFavorites(s: String?): List<Favorite> =
    s?.let { runCatching { favoritesJson.decodeFromString(ListSerializer(Favorite.serializer()), it) }.getOrNull() }.orEmpty()

class SettingsRepository(private val context: Context, scope: CoroutineScope) {
    private object K {
        val alias = stringPreferencesKey("alias")
        val deviceModel = stringPreferencesKey("device_model")
        val deviceType = stringPreferencesKey("device_type")
        val port = intPreferencesKey("port")
        val https = booleanPreferencesKey("https")
        val group = stringPreferencesKey("multicast_group")
        val timeout = longPreferencesKey("discovery_timeout_ms")
        val receive = booleanPreferencesKey("receive")
        val visibleOnReceiveOnly = booleanPreferencesKey("visible_on_receive_only")
        val pinOffered = booleanPreferencesKey("pin_offered")
        val quickSave = stringPreferencesKey("quick_save")
        val requirePin = booleanPreferencesKey("require_pin")
        val destination = stringPreferencesKey("destination")
        val saveHistory = booleanPreferencesKey("save_history")
        val verify = booleanPreferencesKey("verify_checksums")
        val autoFinish = booleanPreferencesKey("auto_finish")
        val create = booleanPreferencesKey("create_checksums")
        val sendMode = stringPreferencesKey("send_mode")
        val favorites = stringPreferencesKey("favorites")
        val webAuto = booleanPreferencesKey("web_auto_accept")
        val background = booleanPreferencesKey("background")
        val shareMenu = booleanPreferencesKey("share_menu")
        val lockTimeout = stringPreferencesKey("lock_timeout")
        val hideScreenshots = booleanPreferencesKey("hide_screenshots")
        val hideRecents = booleanPreferencesKey("hide_recents")
        val httpToken = stringPreferencesKey("http_token")
    }

    /** The settings file. While it can't be read, SendCtrl neither receives nor sends ([known]). */
    val safe = SafePrefs(context.appDataStore, File(context.filesDir, "datastore/sendctrl.preferences_pb")) {
        it[K.hideScreenshots] = true
        it[K.hideRecents] = true
        it[K.receive] = false
        it[K.background] = false
        it[K.quickSave] = QuickSave.OFF.key
        it[K.requirePin] = true
        it[K.webAuto] = false
        it[K.saveHistory] = false
        it[K.pinOffered] = true
    }

    private val prefs: Flow<Preferences> = safe.dataOrCautious

    private val current = MutableStateFlow(safe.cautious.toSettings())
    private val read = MutableStateFlow(false)

    /** The settings; the cautious ones ([safe]) until the saved ones have been read (see [loaded]). */
    val settings: StateFlow<AppSettings> = current

    /**
     * True once the saved settings have been read from storage. Always set after [settings] got its first
     * saved value, so whoever sees `true` here also sees the saved settings.
     */
    val loaded: StateFlow<Boolean> = read

    private val real = MutableStateFlow(false)

    /** [settings] are the saved ones, and not the cautious ones: with those, other devices would see another device. */
    val known: StateFlow<Boolean> = real

    init {
        scope.launch {
            var filled = false
            prefs.collect { p ->
                val s = p.toSettings()
                val shut = p === safe.cautious
                if (!shut && (s.alias.isBlank() || s.httpToken.isBlank() || s.deviceModel.isBlank()) && !filled) {
                    // First start: a made-up name, the phone's model and the plain-HTTP token, kept from now on
                    // (the saved values come round again in a moment).
                    filled = true
                    update { it }
                    return@collect
                }
                current.value = s
                if (!shut) real.value = true
                read.value = true
            }
        }
    }

    /** The saved settings, or null while they can't be read: never what only counts meanwhile. Waits for the first read. */
    suspend fun saved(): AppSettings? {
        loaded.first { it }
        return safe.dataOrCautious.first().takeIf { it !== safe.cautious }?.toSettings()
    }

    private fun Preferences.toSettings() = AppSettings(
        alias = this[K.alias] ?: "",
        deviceModel = this[K.deviceModel] ?: "",
        deviceType = this[K.deviceType]?.takeIf { it in DEVICE_TYPES } ?: "mobile",
        port = this[K.port]?.takeIf { it in 1024..65535 } ?: DEFAULT_PORT,
        https = this[K.https] ?: true,
        multicastGroup = this[K.group] ?: DEFAULT_GROUP,
        discoveryTimeoutMs = this[K.timeout]?.takeIf { it in DISCOVERY_TIMEOUTS } ?: 500L,
        receive = this[K.receive] ?: true,
        visibleOnReceiveOnly = this[K.visibleOnReceiveOnly] ?: false,
        pinOffered = this[K.pinOffered] ?: false,
        quickSave = QuickSave.parse(this[K.quickSave]),
        requirePin = this[K.requirePin] ?: false,
        destination = this[K.destination] ?: "",
        saveHistory = this[K.saveHistory] ?: true,
        verifyChecksums = this[K.verify] ?: true,
        autoFinish = this[K.autoFinish] ?: false,
        createChecksums = this[K.create] ?: false,
        sendMode = SendMode.entries.firstOrNull { it.key == this[K.sendMode] } ?: SendMode.SINGLE,
        favorites = decodeFavorites(this[K.favorites]),
        webAutoAccept = this[K.webAuto] ?: false,
        background = this[K.background] ?: false,
        shareMenu = this[K.shareMenu] ?: true,
        lockTimeout = enumOr(this[K.lockTimeout], LockTimeout.IMMEDIATELY),
        hideScreenshots = this[K.hideScreenshots] ?: false,
        hideRecents = this[K.hideRecents] ?: false,
        httpToken = this[K.httpToken] ?: "",
    )

    /** Saves a change. False when that isn't possible: then nothing changed. */
    suspend fun update(transform: (AppSettings) -> AppSettings): Boolean {
        try {
            safe.edit { p ->
                var s = transform(p.toSettings())
                if (s.alias.isBlank()) s = s.copy(alias = DeviceNames.randomAlias(context.resources.configuration.locales[0].language))
                if (s.deviceModel.isBlank()) s = s.copy(deviceModel = DeviceNames.model())
                if (s.httpToken.isBlank()) s = s.copy(httpToken = java.util.UUID.randomUUID().toString())
                p[K.alias] = s.alias
                p[K.deviceModel] = s.deviceModel
                p[K.deviceType] = s.deviceType
                p[K.port] = s.port
                p[K.https] = s.https
                p[K.group] = s.multicastGroup
                p[K.timeout] = s.discoveryTimeoutMs
                p[K.receive] = s.receive
                p[K.visibleOnReceiveOnly] = s.visibleOnReceiveOnly
                p[K.pinOffered] = s.pinOffered
                p[K.quickSave] = s.quickSave.key
                p[K.requirePin] = s.requirePin
                p[K.destination] = s.destination
                p[K.saveHistory] = s.saveHistory
                p[K.verify] = s.verifyChecksums
                p[K.autoFinish] = s.autoFinish
                p[K.create] = s.createChecksums
                p[K.sendMode] = s.sendMode.key
                p[K.favorites] = encodeFavorites(s.favorites)
                p[K.webAuto] = s.webAutoAccept
                p[K.background] = s.background
                p[K.shareMenu] = s.shareMenu
                p[K.lockTimeout] = s.lockTimeout.name
                p[K.hideScreenshots] = s.hideScreenshots
                p[K.hideRecents] = s.hideRecents
                p[K.httpToken] = s.httpToken
            }
            return true
        } catch (_: IOException) {
            // The settings stay as they were.
            return false
        }
    }
}

private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
    name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

/** This phone's name for other devices. */
object DeviceNames {
    /** A made-up name, as the official apps and SendCtrl for Linux do ("Swift Mango"), in the phone's language. */
    fun randomAlias(language: String, random: java.util.Random = java.util.Random()): String {
        val (a, b) = when (language) {
            "nl" -> listOf("Blije", "Snelle", "Slimme", "Rustige", "Stoere", "Zonnige", "Vrolijke", "Dappere") to listOf("Appel", "Peer", "Kiwi", "Mango", "Banaan", "Druif", "Pruim", "Citroen")
            "fr" -> listOf("Pomme", "Poire", "Mangue", "Banane", "Prune", "Cerise", "Figue", "Pêche") to listOf("Rapide", "Joyeuse", "Calme", "Brillante", "Douce", "Sage", "Vive", "Fière")
            "de" -> listOf("Flinke", "Kluge", "Ruhige", "Mutige", "Sonnige", "Fröhliche", "Schnelle", "Wache") to listOf("Birne", "Kiwi", "Mango", "Banane", "Traube", "Pflaume", "Zitrone", "Feige")
            else -> listOf("Nice", "Swift", "Smart", "Calm", "Brave", "Sunny", "Happy", "Bold") to listOf("Apple", "Pear", "Kiwi", "Mango", "Banana", "Grape", "Plum", "Lemon")
        }
        return "${a[random.nextInt(a.size)]} ${b[random.nextInt(b.size)]}"
    }

    /** "Fairphone FP5" from the build properties. */
    fun model(): String {
        val maker = android.os.Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = android.os.Build.MODEL.orEmpty()
        return (if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model").trim().ifEmpty { "Android" }
    }
}
