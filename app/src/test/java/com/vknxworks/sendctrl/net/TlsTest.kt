package com.vknxworks.sendctrl.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class TlsTest {
    @Test
    fun generatesIdentityWithFingerprint() {
        val id = Identity.generate()
        val fp = id.fingerprint
        assertEquals(64, fp.length)
        assertTrue(fp.all { it.isDigit() || it in 'A'..'F' })
        assertTrue(Tls.isCertFingerprint(fp))
        // The fingerprint is the SHA-256 of the certificate's DER, as LocalSend has it.
        val sha = MessageDigest.getInstance("SHA-256").digest(id.certificate.encoded).joinToString("") { "%02X".format(it) }
        assertEquals(sha, fp)
        assertEquals("CN=SendCtrl User", id.certificate.subjectX500Principal.name)
        id.certificate.verify(id.certificate.publicKey)
        id.certificate.checkValidity()
        // The key round-trips from its stored form.
        val again = Identity(id.certDer, id.keyDer)
        assertEquals(fp, again.fingerprint)
        assertEquals("EC", again.privateKey.algorithm)
        Tls.context(id, fp)
    }

    @Test
    fun derOids() {
        // 1.2.840.10045.4.3.2 (ecdsa-with-SHA256)
        assertEquals("06082a8648ce3d040302", Der.oid("1.2.840.10045.4.3.2").joinToString("") { "%02x".format(it) })
        assertEquals("0603550403", Der.oid("2.5.4.3").joinToString("") { "%02x".format(it) })
    }
}
