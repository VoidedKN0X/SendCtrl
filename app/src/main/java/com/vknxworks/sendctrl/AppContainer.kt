package com.vknxworks.sendctrl

import android.content.Context
import com.vknxworks.sendctrl.data.History
import com.vknxworks.sendctrl.data.Hub
import com.vknxworks.sendctrl.data.Secrets
import com.vknxworks.sendctrl.data.crypto.DataKeyStore
import com.vknxworks.sendctrl.data.crypto.KeystoreWrapper
import com.vknxworks.sendctrl.data.lock.LockVault
import com.vknxworks.sendctrl.data.settings.SettingsRepository
import com.vknxworks.sendctrl.ui.lock.AppLock
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/** Manual dependency container; one per process. */
class AppContainer(val context: Context) {
    /**
     * Background work that outlives a screen (saving the history and settings). A failure there (for example a
     * full disk) must never close the app, so it's dropped here instead of crashing.
     */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    val settings = SettingsRepository(context, appScope)

    /**
     * The key the history, this device's certificate key and the receive PIN are encrypted with at rest. Nothing is
     * asked of the phone's secure hardware here: that happens on a background thread, the first time it's needed.
     */
    private val dataKeys = DataKeyStore(context.filesDir, KeystoreWrapper("sendctrl_data_at_rest"))

    /** This device's certificate (its LocalSend ID) and the receive PIN. */
    val secrets = Secrets(context.filesDir, dataKeys, appScope, ::notSaved, com.vknxworks.sendctrl.data.KEEP_TRYING)

    /** What arrived: files and messages. */
    val history = History(context.filesDir, dataKeys, appScope, { com.vknxworks.sendctrl.data.Files.delete(context, android.net.Uri.parse(it)) }, ::notSaved, com.vknxworks.sendctrl.data.KEEP_TRYING)

    /** The LocalSend engine and what the screens show of it. */
    val hub = Hub(context, appScope, settings, secrets, history)

    private fun notSaved() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(context, R.string.not_saved, android.widget.Toast.LENGTH_LONG).show() }
    }

    /** The app lock's PIN and fingerprint key (the shared Ctrl series lock). */
    val vault = LockVault(context, "sendctrl")

    /** Turns the app lock on with [pin]. */
    suspend fun enableLock(pin: String) {
        // Unlocked first, so the lock screen doesn't flash up while the PIN is being saved.
        AppLock.markUnlocked()
        withContext(Dispatchers.Default) { vault.setUp(pin) }
    }

    /** After the PIN was confirmed. Nothing is sealed with the lock here. Throws, still on, when it can't or the app locked. */
    fun disableLock() = vault.turnOff()

    /**
     * The key behind the PIN can't be used any more and the fingerprint doesn't open the lock either. Unlike "Forgot
     * PIN?" everything stays: nothing is encrypted with that key. The old lock stays until [pin] is saved, so cut off
     * before that, this can be done again.
     */
    suspend fun replaceLostLock(pin: String): Unit = withContext(Dispatchers.Default) { vault.setUp(pin) }

    /**
     * "Forgot PIN?": the PIN can't be recovered, and skipping it would make the lock pointless, so what the lock
     * protects (the receive history) is cleared and the lock turned off, as on Linux. The received files stay.
     */
    suspend fun forgetEverything(): Boolean {
        try {
            history.clearNow()
        } catch (_: java.io.IOException) {
            // Still on the phone: the lock stays on.
            return false
        }
        // Before the lock: with that off its page closes, and what comes after it here would no longer be done.
        withContext(Dispatchers.Main) { hub.forgetPicks() }
        // The lock last; when that can't be saved it stays on.
        try {
            vault.disable()
        } catch (_: java.io.IOException) {
            return false
        }
        AppLock.markUnlocked()
        return true
    }

    fun onLocked() {
        vault.close()
    }

    fun onUnlocked() {
        AppLock.markUnlocked()
    }

    init {
        AppLock.onLocked = { onLocked() }
    }
}

val Context.container: AppContainer
    get() = (applicationContext as SendCtrlApp).container
