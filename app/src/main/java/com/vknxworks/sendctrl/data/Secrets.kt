package com.vknxworks.sendctrl.data

import com.vknxworks.sendctrl.data.crypto.DataKeyStore
import com.vknxworks.sendctrl.data.crypto.SealedFile
import com.vknxworks.sendctrl.net.Identity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Base64

/**
 * This device's certificate and private key (the LocalSend device ID is the certificate's SHA-256) and the receive
 * PIN, in one file sealed with the data key, whose own key never leaves the phone's secure hardware. A copy of the
 * file alone can't pose as this phone. If the key can't be had, the identity only lasts until SendCtrl stops (other
 * devices then see a new device next time), as on Linux without a keyring; an unreadable file is never overwritten.
 */
class Secrets(dir: File, private val keys: DataKeyStore) {
    @Serializable
    private data class Stored(val cert: String = "", val key: String = "", val pin: String = "")

    private val file = File(dir, "secrets.bin")
    private val tmp = File(dir, "secrets.bin.tmp")
    private val aside = File(dir, "secrets.bin.unreadable")
    private val json = Json { ignoreUnknownKeys = true }
    private var stored: Stored? = null
    private var identity: Identity? = null

    /** False when the identity couldn't be saved (it changes at the next start). */
    @Volatile var saved = false
        private set

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)

    @Synchronized
    private fun read(): Stored? {
        stored?.let { return it }
        val key = keys.get(create = true) ?: return null
        if (!file.exists()) return null
        return try {
            json.decodeFromString(Stored.serializer(), SealedFile.open(key, file.readBytes()).toString(Charsets.UTF_8)).also { stored = it }
        } catch (e: Exception) {
            // Keep what can't be read for later instead of overwriting it.
            runCatching { aside.delete(); file.renameTo(aside) }
            null
        }
    }

    @Synchronized
    private fun write(s: Stored): Boolean {
        val key = keys.get(create = true) ?: return false
        val sealed = SealedFile.sealChecked(key, json.encodeToString(Stored.serializer(), s).toByteArray()) ?: return false
        return try {
            SealedFile.writeAtomic(file, tmp, sealed)
            stored = s
            true
        } catch (e: Exception) {
            false
        }
    }

    /** The saved identity, or a new one (saved when possible). Slow the first time: call it off the main thread. */
    @Synchronized
    fun identity(): Identity {
        identity?.let { return it }
        val s = read()
        if (s != null && s.cert.isNotEmpty()) {
            val id = runCatching { Identity(unb64(s.cert), unb64(s.key)).also { it.privateKey } }.getOrNull()
            if (id != null) {
                saved = true
                return id.also { identity = it }
            }
        }
        val id = Identity.generate()
        saved = write((s ?: Stored()).copy(cert = b64(id.certDer), key = b64(id.keyDer)))
        identity = id
        return id
    }

    /** The receive PIN; null when there's none or it can't be read. */
    @Synchronized
    fun receivePin(): String? = read()?.pin?.takeIf { it.isNotEmpty() }

    /** Saves (or with null forgets) the receive PIN. False when it couldn't be saved. */
    @Synchronized
    fun setReceivePin(pin: String?): Boolean {
        val s = read() ?: identity().let { read() } ?: Stored()
        return write(s.copy(pin = pin.orEmpty()))
    }
}
