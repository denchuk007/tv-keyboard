package com.tvkeyboard.app.protocol

import android.content.Context
import android.os.Build
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Generates and persists the client RSA-2048 self-signed X.509 certificate
 * required for mutual TLS pairing and sessions with Android TV.
 */
class CertificateManager(context: Context) {

    private val certFile = File(context.filesDir, "tv_client_cert.der")
    private val keyFile = File(context.filesDir, "tv_client_key.pk8")

    private val clientCertificate: X509Certificate
    private val clientPrivateKey: PrivateKey

    init {
        val loaded = loadExisting()
        if (loaded != null) {
            clientCertificate = loaded.first
            clientPrivateKey = loaded.second
        } else {
            val generated = generateAndSave()
            clientCertificate = generated.first
            clientPrivateKey = generated.second
        }
    }

    val clientModulus: BigInteger
        get() = (clientCertificate.publicKey as RSAPublicKey).modulus

    val clientExponent: BigInteger
        get() = (clientCertificate.publicKey as RSAPublicKey).publicExponent

    fun createSslContext(): SSLContext {
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry(
                "client",
                clientPrivateKey,
                EMPTY_PASSWORD,
                arrayOf(clientCertificate)
            )
        }

        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, EMPTY_PASSWORD)
        }

        // Android TV uses self-signed certificates on the LAN; trust is established
        // via the SHA-256 PIN challenge during Polo pairing.
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
        )

        return SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, trustAll, SecureRandom())
        }
    }

    private fun loadExisting(): Pair<X509Certificate, PrivateKey>? {
        if (!certFile.exists() || !keyFile.exists()) return null
        return try {
            val certFactory = CertificateFactory.getInstance("X.509")
            val cert = certFactory.generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
            val keySpec = PKCS8EncodedKeySpec(keyFile.readBytes())
            val key = KeyFactory.getInstance("RSA").generatePrivate(keySpec)
            cert to key
        } catch (_: Exception) {
            certFile.delete()
            keyFile.delete()
            null
        }
    }

    private fun generateAndSave(): Pair<X509Certificate, PrivateKey> {
        val keyPairGen = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }
        val keyPair = keyPairGen.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 20L * 365 * 24 * 60 * 60 * 1000)
        val serial = BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE)

        val safeModel = Build.MODEL.replace(",", " ").ifBlank { "AndroidPhone" }
        val subject = X500Name("CN=atvremote/$safeModel, O=TvKeyboard, C=RU")

        val certBuilder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            subject,
            keyPair.public
        )

        val signer = JcaContentSignerBuilder("SHA256withRSA")
            .build(keyPair.private)

        val holder = certBuilder.build(signer)
        val cert = JcaX509CertificateConverter()
            .setProvider(BouncyCastleProvider())
            .getCertificate(holder)

        certFile.writeBytes(cert.encoded)
        keyFile.writeBytes(keyPair.private.encoded)

        return cert to keyPair.private
    }

    companion object {
        private val EMPTY_PASSWORD = CharArray(0)
    }
}
