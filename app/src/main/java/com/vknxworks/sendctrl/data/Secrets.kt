package com.vknxworks.sendctrl.data

import com.vknxworks.sendctrl.data.crypto.DataKeyStore
import com.vknxworks.sendctrl.data.crypto.Kept
import com.vknxworks.sendctrl.data.crypto.KeptFile
import com.vknxworks.sendctrl.net.Identity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Base64

/**
 * How soon the phone's secure storage is asked again while it gives no key: soon at first, then every five minutes for a
 * day. SendCtrl can run in the background for days without anyone who taps "Try again".
 */
val KEEP_TRYING: List<Long> = listOf(300L, 1_000L, 4_000L, 15_000L, 60_000L) + List(288) { 300_000L }

/**
 * This device's certificate and private key (the LocalSend device ID is the certificate's SHA-256) and the receive
 * PIN, in one file sealed with the data key, whose own key never leaves the phone's secure hardware. A copy of the
 * file alone can't pose as this phone.
 *
 * A new identity is made when there never was one, or when you choose to ([startNew]): never because the phone's secure
 * storage doesn't answer or lost its key. Until the file opens there is none, and SendCtrl neither receives nor sends.
 */
class Secrets(private val dir: File, keys: DataKeyStore, scope: CoroutineScope, onNotSaved: () -> Unit = {}, retries: List<Long>? = null) {
    @Serializable
    internal data class Stored(
        val cert: String = "",
        val key: String = "",
        val pin: String = "",
        /** Identities made while an older one couldn't be opened, which has come back since. Kept, not used. */
        val others: List<Pair<String, String>> = emptyList(),
    )

    @Volatile private var stored = Stored()
    private val kept = file(dir, keys).let { f ->
        if (retries == null) Kept(f, Stored(), keys, scope, onChange = { stored = it }, onNotSaved = onNotSaved)
        else Kept(f, Stored(), keys, scope, onChange = { stored = it }, onNotSaved = onNotSaved, retries = retries)
    }
    private val making = Mutex()
    @Volatile private var identity: Identity? = null

    /** The file has been read, or can't be opened ([unreadable]). */
    val ready: StateFlow<Boolean> = kept.ready
    /** The file can't be opened. It stays as it is. */
    val unreadable: StateFlow<Boolean> = kept.unreadable
    val mayStartNew: StateFlow<Boolean> = kept.mayStartEmpty

    /** False when the identity couldn't be saved yet (it would change at the next start). */
    val saved: Boolean get() = File(dir, FILE).exists()

    init {
        kept.start()
    }

    /** The saved identity, or a new one when there never was one. Waits for as long as the file can't be opened. */
    suspend fun identity(): Identity = making.withLock {
        identity?.let { return it }
        kept.ready.first { it }
        kept.unreadable.first { !it }
        val now = stored
        val id = if (now.cert.isNotEmpty()) of(now.cert, now.key) else Identity.generate().also { new ->
            kept.change { it.copy(cert = b64(new.certDer), key = b64(new.keyDer)) }
        }
        identity = id
        id
    }

    /** The receive PIN; null when there's none or it can't be read. */
    fun receivePin(): String? = stored.pin.takeIf { it.isNotEmpty() }

    /** Saves (or with null forgets) the receive PIN. False when it can't be: the file doesn't open. */
    suspend fun setReceivePin(pin: String?): Boolean = kept.change { it.copy(pin = pin.orEmpty()) }

    /** "Try again". */
    fun retry() = kept.retry()

    /** Your choice: keeps what can't be opened aside, for a new identity. False: that didn't work, nothing changed. */
    suspend fun startNew(): Boolean = kept.startEmpty()

    companion object {
        private const val FILE = "secrets.bin"
        private val json = Json { ignoreUnknownKeys = true }
        private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
        private fun unb64(s: String) = Base64.getDecoder().decode(s)
        private fun of(cert: String, key: String) = Identity(unb64(cert), unb64(key)).also { it.privateKey }

        internal fun file(dir: File, keys: DataKeyStore) = KeptFile(
            dir, FILE, keys, Stored(),
            // Something that isn't an identity is kept, like a file that can't be opened.
            decode = { json.decodeFromString(Stored.serializer(), it).also { s -> if (s.cert.isNotEmpty()) of(s.cert, s.key) } },
            encode = { json.encodeToString(Stored.serializer(), it) },
            merge = ::join,
        )

        /** The [older] identity is the one other devices know: it is used again. The PIN of [now] counts, if it has one. */
        internal fun join(now: Stored, older: Stored): Stored = when {
            older.cert.isEmpty() -> now.copy(pin = now.pin.ifEmpty { older.pin })
            now.cert.isEmpty() || now.cert == older.cert -> older.copy(pin = now.pin.ifEmpty { older.pin }, others = (older.others + now.others).distinct())
            else -> older.copy(pin = now.pin.ifEmpty { older.pin }, others = (older.others + now.others + (now.cert to now.key)).distinct())
        }
    }
}
