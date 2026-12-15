package com.vknxworks.sendctrl.net

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * HTTPS as LocalSend does it: every device has a self-signed certificate, and the SHA-256 of that certificate
 * (upper-case hex) is its fingerprint, the device ID. There is no CA: a connection is trusted for being the
 * device with that fingerprint, which the TLS handshake proves (the peer must hold the certificate's private key).
 *
 * Both sides show their certificate: the server its own, and the client the same certificate as a client
 * certificate, so the receiver knows who is sending (the official apps require it).
 */
class Identity(val certDer: ByteArray, val keyDer: ByteArray) {
    val fingerprint: String = Tls.fingerprint(certDer)
    val certificate: X509Certificate by lazy {
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
    }
    val privateKey: PrivateKey by lazy {
        KeyFactory.getInstance(certificate.publicKey.algorithm).generatePrivate(PKCS8EncodedKeySpec(keyDer))
    }

    companion object {
        /** A new P-256 key and a self-signed certificate valid for 20 years ("CN=SendCtrl User", as on Linux). */
        fun generate(now: ZonedDateTime = ZonedDateTime.now(ZoneOffset.UTC)): Identity {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
            val kp = kpg.generateKeyPair()
            val name = Der.seq(Der.set(Der.seq(Der.oid("2.5.4.3"), Der.utf8("SendCtrl User"))))
            val sigAlg = Der.seq(Der.oid("1.2.840.10045.4.3.2")) // ecdsa-with-SHA256
            val serial = ByteArray(16).also(SecureRandom()::nextBytes).also { it[0] = (it[0].toInt() and 0x7F or 0x01).toByte() }
            val from = ZonedDateTime.of(now.year - 1, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)
            val until = ZonedDateTime.of(now.year + 20, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)
            val tbs = Der.seq(
                Der.explicit(0, Der.int(BigInteger.valueOf(2))),
                Der.int(BigInteger(1, serial)),
                sigAlg,
                name,
                Der.seq(Der.time(from), Der.time(until)),
                name,
                kp.public.encoded,
            )
            val sig = Signature.getInstance("SHA256withECDSA").run {
                initSign(kp.private)
                update(tbs)
                sign()
            }
            val cert = Der.seq(tbs, sigAlg, Der.bitString(sig))
            return Identity(cert, kp.private.encoded)
        }
    }
}

object Tls {
    /** The LocalSend fingerprint of a certificate: SHA-256 of its DER, upper-case hex. */
    fun fingerprint(certDer: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certDer).joinToString("") { "%02X".format(it) }

    /** A 64-character hex fingerprint (a certificate's), as opposed to a plain-HTTP device's random token. */
    fun isCertFingerprint(fp: String): Boolean = fp.length == 64 && fp.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }

    private const val ALIAS = "sendctrl"

    /** Shows [id]'s certificate as server and as client certificate. */
    private class KeyManager(private val id: Identity) : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = alias(keyType)
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = alias(keyType)
        override fun getCertificateChain(alias: String?) = arrayOf(id.certificate)
        override fun getPrivateKey(alias: String?) = id.privateKey

        /** Only for the key type this key is (EC), so TLS 1.2 doesn't pick an RSA cipher suite for it. */
        private fun alias(keyType: String?): String? =
            if (keyType == null || keyType.startsWith("EC") || keyType == id.privateKey.algorithm) ALIAS else null
    }

    /**
     * Accepts any self-signed certificate, but only the one with [expected] fingerprint when given. As a server it
     * takes any client certificate: its fingerprint is checked against the sender's claim later.
     */
    private class PeerTrust(private val expected: String?) : X509ExtendedTrustManager() {
        private fun check(chain: Array<out X509Certificate>?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("no certificate")
            if (expected != null) {
                val got = fingerprint(leaf.encoded)
                if (!got.equals(expected, ignoreCase = true)) throw CertificateException("certificate fingerprint mismatch: expected $expected, got $got")
            }
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {}
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    fun context(id: Identity, expected: String?): SSLContext =
        SSLContext.getInstance("TLS").apply { init(arrayOf(KeyManager(id)), arrayOf(PeerTrust(expected)), SecureRandom()) }
}

/** Just enough DER to write a self-signed certificate. */
internal object Der {
    private fun tlv(tag: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val n = body.size
        when {
            n < 0x80 -> out.write(n)
            n < 0x100 -> { out.write(0x81); out.write(n) }
            n < 0x10000 -> { out.write(0x82); out.write(n shr 8); out.write(n and 0xFF) }
            else -> { out.write(0x83); out.write(n shr 16); out.write(n shr 8 and 0xFF); out.write(n and 0xFF) }
        }
        out.write(body)
        return out.toByteArray()
    }

    private fun cat(parts: Array<out ByteArray>): ByteArray = ByteArrayOutputStream().apply { parts.forEach { write(it) } }.toByteArray()

    fun seq(vararg parts: ByteArray) = tlv(0x30, cat(parts))
    fun set(vararg parts: ByteArray) = tlv(0x31, cat(parts))
    fun explicit(n: Int, body: ByteArray) = tlv(0xA0 + n, body)
    fun int(v: BigInteger) = tlv(0x02, v.toByteArray())
    fun utf8(s: String) = tlv(0x0C, s.toByteArray(Charsets.UTF_8))
    fun bitString(b: ByteArray) = tlv(0x03, byteArrayOf(0) + b)

    fun oid(dotted: String): ByteArray {
        val p = dotted.split('.').map { it.toLong() }
        val out = ByteArrayOutputStream()
        out.write((p[0] * 40 + p[1]).toInt())
        for (v in p.drop(2)) {
            val bytes = ArrayList<Int>()
            var x = v
            bytes.add((x and 0x7F).toInt())
            x = x shr 7
            while (x > 0) {
                bytes.add((x and 0x7F).toInt() or 0x80)
                x = x shr 7
            }
            bytes.reversed().forEach(out::write)
        }
        return tlv(0x06, out.toByteArray())
    }

    /** UTCTime before 2050, GeneralizedTime after (RFC 5280). */
    fun time(t: ZonedDateTime): ByteArray =
        if (t.year < 2050) tlv(0x17, t.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")).toByteArray(Charsets.US_ASCII))
        else tlv(0x18, t.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'")).toByteArray(Charsets.US_ASCII))
}
