package com.vknxworks.sendctrl.data.settings

import com.vknxworks.sendctrl.net.QuickSave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SettingsBackupTest {
    @Test
    fun roundTripAndStricterOnly() {
        val fav = Favorite("AB".repeat(32), "Laptop", "10.0.0.9", 53317, true, "desktop")
        val s = AppSettings(alias = "Swift Mango", deviceModel = "Phone X", port = 53320, quickSave = QuickSave.FAVORITES, https = false,
            favorites = listOf(fav), sendMode = SendMode.LINK, lockTimeout = LockTimeout.MINUTES_5, hideRecents = true, discoveryTimeoutMs = 2000)
        val text = SettingsBackups.export(SettingsBackups.from(s, wallpaperColour = false, reduceTransparency = true, appVersion = "0.1.0", now = "2026-01-02T10:00:00+01:00"))
        // The Linux settings.json names.
        assertTrue(text.contains("\"quick_save\": \"favorites\""))
        assertTrue(text.contains("\"system_accent\": false"))
        val b = SettingsBackups.parse(text)
        assertEquals(false, b.wallpaperColour)
        assertEquals(true, b.reduceTransparency)
        val cur = AppSettings(lockTimeout = LockTimeout.MINUTE_1, quickSave = QuickSave.OFF, https = true)
        val back = SettingsBackups.apply(b, cur)
        assertEquals("Swift Mango", back.alias)
        assertEquals(53320, back.port)
        assertEquals(SendMode.LINK, back.sendMode)
        assertEquals(listOf(fav), back.favorites)
        assertEquals(2000L, back.discoveryTimeoutMs)
        // A file never makes Quick save ask less, turns encryption off, makes "Lock again" wait longer or turns hiding off.
        assertEquals(QuickSave.OFF, back.quickSave)
        assertTrue(back.https)
        assertEquals(LockTimeout.MINUTE_1, back.lockTimeout)
        assertTrue(back.hideRecents)
        assertEquals(QuickSave.OFF, SettingsBackups.apply(b, AppSettings(quickSave = QuickSave.ON)).let { SettingsBackups.apply(SettingsBackup(quickSave = "off"), it) }.quickSave)
        assertEquals(QuickSave.FAVORITES, SettingsBackups.apply(b, AppSettings(quickSave = QuickSave.ON)).quickSave)
        assertEquals(LockTimeout.IMMEDIATELY, SettingsBackups.apply(SettingsBackup(lockTimeout = "IMMEDIATELY"), cur).lockTimeout)
    }

    /** SendCtrl for Linux's settings.json restores here (its own fields are ignored, secrets never taken). */
    @Test
    fun linuxSettingsJson() {
        val linux = """{
          "theme": "black", "system_accent": true, "reduce_transparency": false, "alias": "Calm Kiwi", "device_model": "Fairphone 6",
          "device_type": "mobile", "port": 53317, "https": true, "multicast_group": "224.0.0.168", "discovery_timeout_ms": 1000,
          "receive": true, "quick_save": "on", "require_pin": true, "pin_sealed": "c2VjcmV0", "destination": "/home/user/Downloads/SendCtrl",
          "save_history": false, "verify_checksums": true, "auto_finish": true, "create_checksums": true, "send_mode": "multiple",
          "favorites": [{"fingerprint": "FF", "alias": "Desk", "ip": "10.0.0.2", "port": 53317, "https": true, "kind": "desktop"}],
          "web_auto_accept": true, "background": true, "open_with": false, "lock_timeout": "HOUR_1", "http_token": "abc"
        }"""
        val s = SettingsBackups.apply(SettingsBackups.parse(linux), AppSettings(lockTimeout = LockTimeout.RESTART, quickSave = QuickSave.ON, httpToken = "mine", destination = ""))
        assertEquals("Calm Kiwi", s.alias)
        assertEquals("Fairphone 6", s.deviceModel)
        assertEquals("224.0.0.168", s.multicastGroup)
        assertEquals(1000L, s.discoveryTimeoutMs)
        assertEquals(QuickSave.ON, s.quickSave)
        assertFalse(s.saveHistory)
        assertTrue(s.autoFinish)
        assertTrue(s.createChecksums)
        assertEquals(SendMode.MULTIPLE, s.sendMode)
        assertEquals("Desk", s.favorites.single().alias)
        assertTrue(s.webAutoAccept)
        assertTrue(s.background)
        assertEquals(LockTimeout.HOUR_1, s.lockTimeout)
        // Never the PIN, the token or a Linux path.
        assertFalse(s.requirePin)
        assertEquals("mine", s.httpToken)
        assertEquals("", s.destination)
    }

    @Test
    fun badValuesKeepTheCurrentOnes() {
        val b = SettingsBackups.parse("""{"format":"sendctrl-settings","version":1,"port":80,"multicast_group":"10.0.0.1","device_type":"toaster","discovery_timeout_ms":3,"send_mode":"x","alias":"  "}""")
        val cur = AppSettings(alias = "Me", port = 53317)
        val s = SettingsBackups.apply(b, cur)
        assertEquals(cur, s)
    }

    @Test
    fun rejectsOtherFiles() {
        for (text in listOf("{}", "[]", "not json", """{"format":"docctrl-settings","version":1}""", """{"alias":"x"}""")) {
            try {
                SettingsBackups.parse(text)
                fail("accepted $text")
            } catch (e: BackupFormatException) {
                assertFalse(e.newer)
            }
        }
        try {
            SettingsBackups.parse("""{"format":"sendctrl-settings","version":2}""")
            fail("accepted a newer file")
        } catch (e: BackupFormatException) {
            assertTrue(e.newer)
        }
    }

    @Test
    fun randomAliases() {
        val r = java.util.Random(1)
        repeat(20) {
            val a = DeviceNames.randomAlias("nl", r)
            assertEquals(2, a.split(' ').size)
        }
        assertTrue(DeviceNames.randomAlias("xx").split(' ').size == 2)
    }
}
