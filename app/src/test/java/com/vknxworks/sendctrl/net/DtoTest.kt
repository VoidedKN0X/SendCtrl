package com.vknxworks.sendctrl.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Linux port's dto.rs and server.rs tests, plus the JSON shapes of the official apps. */
class DtoTest {
    @Test
    fun parsesOfficialAnnouncement() {
        val j = """{"alias":"Nice Orange","version":"2.0","deviceModel":"Samsung","deviceType":"mobile","fingerprint":"abc","port":53317,"protocol":"https","download":true,"announce":true}"""
        val d = Dto.json.decodeFromString(InfoDto.serializer(), j)
        assertTrue(d.wantsAnswer())
        assertEquals(53317, d.port)
        assertFalse(d.isV1())
        val dev = Device.fromInfo(d, "10.0.0.5", d.fingerprint)
        assertTrue(dev.https)
        assertEquals(DeviceType.MOBILE, dev.kind)
        assertEquals("Samsung", dev.model)
    }

    @Test
    fun parsesV1Announcement() {
        val j = """{"alias":"Old","deviceModel":null,"deviceType":"desktop","fingerprint":"x","announcement":true}"""
        val d = Dto.json.decodeFromString(InfoDto.serializer(), j)
        assertTrue(d.wantsAnswer())
        assertTrue(d.isV1())
        val dev = Device.fromInfo(d, "10.0.0.6", "x")
        // v1 had no HTTPS.
        assertFalse(dev.https)
        assertEquals(DEFAULT_PORT, dev.port)
        assertNull(dev.model)
    }

    @Test
    fun unknownTypeIsDesktopAndBlankAliasIsTheAddress() {
        val d = Device.fromInfo(InfoDto(alias = " ", deviceType = "toaster", fingerprint = "f"), "10.1.1.1", "f")
        assertEquals(DeviceType.DESKTOP, d.kind)
        assertEquals("10.1.1.1", d.alias)
        assertEquals(DeviceType.SERVER, DeviceType.parse("SERVER"))
    }

    @Test
    fun announcementJsonHasBothFlags() {
        val j = Dto.json.encodeToString(InfoDto.serializer(), InfoDto(alias = "A", version = "2.2", fingerprint = "F", port = 53317, protocol = "https", announce = true, announcement = true))
        assertTrue(j.contains("\"announce\":true"))
        assertTrue(j.contains("\"announcement\":true"))
        assertTrue(j.contains("\"version\":\"2.2\""))
        assertFalse(j.contains("deviceModel"))
    }

    @Test
    fun messageDetection() {
        val f = FileDto("a", "a.txt", 5, "text/plain", preview = "hello")
        assertEquals("hello", Dto.messageOf(mapOf("a" to f)))
        assertNull(Dto.messageOf(mapOf("a" to f.copy(size = 1_000_000))))
        assertNull(Dto.messageOf(mapOf("a" to f, "b" to f.copy(id = "b"))))
        assertNull(Dto.messageOf(mapOf("a" to f.copy(fileType = "image/png"))))
        assertEquals("hello", Dto.messageOf(mapOf("a" to f.copy(fileType = "text"))))
    }

    @Test
    fun v1FileTypes() {
        assertEquals("image", Dto.v1FileType("image/jpeg"))
        assertEquals("video", Dto.v1FileType("video/mp4"))
        assertEquals("pdf", Dto.v1FileType("application/pdf"))
        assertEquals("text", Dto.v1FileType("text/plain"))
        assertEquals("other", Dto.v1FileType("application/zip"))
    }

    @Test
    fun prepareUploadOfficialShape() {
        val j = """{"info":{"alias":"Nice Orange","version":"2.1","deviceModel":"Samsung","deviceType":"mobile","fingerprint":"random string","port":53317,"protocol":"https","download":true},
            "files":{"some file id":{"id":"some file id","fileName":"my image.png","size":324242,"fileType":"image/jpeg","sha256":"*sha256 hash*","preview":"*preview data*","metadata":{"modified":"2021-01-01T12:34:56Z","accessed":"2021-01-01T12:34:56Z"}}}}"""
        val r = Dto.json.decodeFromString(PrepareUploadRequest.serializer(), j)
        assertEquals("my image.png", r.files["some file id"]!!.fileName)
        assertEquals("2021-01-01T12:34:56Z", r.files["some file id"]!!.metadata!!.modified)
    }

    @Test
    fun keepsNamesInside() {
        assertEquals("etc/passwd", Names.safeRelative("../../etc/passwd"))
        assertEquals("abs/x.txt", Names.safeRelative("/abs/x.txt"))
        assertEquals("Folder/sub/a.jpg", Names.safeRelative("Folder/sub/a.jpg"))
        assertEquals("a/b", Names.safeRelative("a\\..\\b"))
        assertEquals("file", Names.safeRelative(".."))
        assertEquals(255, Names.safeRelative("x".repeat(400)).length)
    }

    @Test
    fun uniqueNames() {
        val taken = setOf("a.txt", "a (1).txt", "noext")
        assertEquals("a (2).txt", Names.unique("a.txt") { it in taken })
        assertEquals("noext (1)", Names.unique("noext") { it in taken })
        assertEquals("b.txt", Names.unique("b.txt") { it in taken })
        assertEquals(".hidden (1)", Names.unique(".hidden") { it == ".hidden" })
    }

    @Test
    fun fileTimes() {
        assertEquals(1609504496L, Names.parseTime("2021-01-01T12:34:56Z")!!.epochSecond)
        assertEquals(1609504496L, Names.parseTime("2021-01-01T13:34:56.000+01:00")!!.epochSecond)
        assertNull(Names.parseTime("yesterday"))
        assertNull(Names.parseTime(null))
        assertEquals("2021-01-01T12:34:56Z", Names.iso(1609504496_123L))
    }

    @Test
    fun fingerprintRules() {
        assertEquals("ab" to true, Server.senderFingerprint("AB", true, "ab"))
        assertNull(Server.senderFingerprint("XX", true, "ab"))
        assertEquals("x" to true, Server.senderFingerprint("x", false, null))
        assertEquals("x" to false, Server.senderFingerprint("x", true, null))
        // No claim at all: the certificate says who it is.
        assertEquals("ab" to true, Server.senderFingerprint("", true, "ab"))
    }

    @Test
    fun scanTargetsSkipOwnAddress() {
        val t = Ifaces.scanTargets(Iface("wlan0", "10.4.5.20", 24))
        assertEquals(253, t.size)
        assertFalse("10.4.5.20" in t)
        assertTrue("10.4.5.1" in t && "10.4.5.254" in t)
    }

    @Test
    fun cellularInterfacesAreLeftOut() {
        for (n in listOf("wlan0", "wlan1", "ap0", "swlan0", "eth0", "usb0", "rndis0", "enp3s0", "va")) assertTrue(n, Ifaces.usable(n))
        for (n in listOf("rmnet_data0", "rmnet0", "qmapmux0.0", "qmapmux0.1", "wwan0", "ccmni1", "v4-rmnet_data0", "dummy0")) assertFalse(n, Ifaces.usable(n))
    }

    @Test
    fun subnets() {
        val a = java.net.InetAddress.getByName("10.77.0.1")
        assertTrue(com.vknxworks.sendctrl.data.sameSubnet(a, 24, java.net.InetAddress.getByName("10.77.0.200")))
        assertFalse(com.vknxworks.sendctrl.data.sameSubnet(a, 24, java.net.InetAddress.getByName("10.77.1.2")))
        assertTrue(com.vknxworks.sendctrl.data.sameSubnet(a, 16, java.net.InetAddress.getByName("10.77.1.2")))
        assertTrue(com.vknxworks.sendctrl.data.sameSubnet(java.net.InetAddress.getByName("172.16.42.1"), 20, java.net.InetAddress.getByName("172.16.47.9")))
        assertFalse(com.vknxworks.sendctrl.data.sameSubnet(a, 24, java.net.InetAddress.getByName("fe80::1")))
    }

    @Test
    fun textItems() {
        val short = Item.text("hi")
        assertEquals("hi", short.preview)
        assertTrue(short.name.endsWith(".txt"))
        val long = Item.text("x".repeat(Dto.MAX_MESSAGE_BYTES + 1))
        assertNull(long.preview)
        assertEquals((Dto.MAX_MESSAGE_BYTES + 1).toLong(), long.size)
    }
}
