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
    val secrets = Secrets(context.filesDir, dataKeys)

    /** What arrived: files and messages. */
    val history = History(context, dataKeys, appScope)

    /** The LocalSend engine and what the screens show of it. */
    val hub = Hub(context, appScope, settings, secrets, history)

    /** The app lock's PIN and fingerprint key (the shared Ctrl series lock). */
    val vault = LockVault(context, "sendctrl")

    /** Turns the app lock on with [pin]. */
    suspend fun enableLock(pin: String) {
        // Unlocked first, so the lock screen doesn't flash up while the PIN is being saved.
        AppLock.markUnlocked()
        withContext(Dispatchers.Default) { vault.setUp(pin) }
    }

    /** Turns the app lock off (after the PIN was confirmed). */
    fun disableLock() {
        vault.disable()
    }

    /**
     * "Forgot PIN?": the PIN can't be recovered, and skipping it would make the lock pointless, so what the lock
     * protects (the receive history) is cleared and the lock turned off, as on Linux. The received files stay.
     */
    suspend fun forgetEverything() {
        withContext(Dispatchers.IO) { history.clearNow() }
        vault.disable()
        AppLock.markUnlocked()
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
