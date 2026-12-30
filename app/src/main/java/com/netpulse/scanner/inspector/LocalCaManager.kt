package com.netpulse.scanner.inspector

import android.content.Context
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * Generates a unique per-device local developer Root CA (stored privately in app filesDir)
 * and issues short-lived leaf certificates on demand for opt-in HTTPS debugging in the
 * local proxy. Only the PUBLIC `.crt` file is ever exported when the user chooses.
 */
class LocalCaManager(private val context: Context) {
    private val caDir = File(context.filesDir, "proxy_ca").apply { mkdirs() }
    private val caCertFile = File(caDir, "root_ca.der")
    private val caKeyFile = File(caDir, "root_ca.key")
    private val leafCache = ConcurrentHashMap<String, SSLContext>()

    @Volatile private var caCert: X509Certificate? = null
    @Volatile private var caKey: PrivateKey? = null

    @Synchronized
    fun ensureRootCa(): Pair<X509Certificate, PrivateKey> {
        val existingCert = caCert
        val existingKey = caKey
        if (existingCert != null && existingKey != null) return existingCert to existingKey

        if (caCertFile.exists() && caKeyFile.exists()) {
            val loaded = runCatching {
                val cf = CertificateFactory.getInstance("X.509")
                val cert = caCertFile.inputStream().use { cf.generateCertificate(it) as X509Certificate }
                val keySpec = PKCS8EncodedKeySpec(caKeyFile.readBytes())
                val key = KeyFactory.getInstance("RSA").generatePrivate(keySpec)
                cert to key
            }.getOrNull()
            if (loaded != null) {
                caCert = loaded.first
                caKey = loaded.second
                return loaded
            }
        }

        // Generate brand-new RSA-2048 Root CA unique to this phone
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }
        val kp = kpg.generateKeyPair()
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60L * 60L * 1000L)
        val notAfter = Date(now + 3L * 365L * 24L * 60L * 60L * 1000L)
        val issuer = X500Name("CN=NetPulse Local Proxy CA, O=NetPulse Local Debug")
        val serial = BigInteger(64, SecureRandom()).abs()
        val extUtils = JcaX509ExtensionUtils()

        val builder = JcaX509v3CertificateBuilder(issuer, serial, notBefore, notAfter, issuer, kp.public)
            .addExtension(Extension.basicConstraints, true, BasicConstraints(true))
            .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
            .addExtension(Extension.subjectKeyIdentifier, false, extUtils.createSubjectKeyIdentifier(kp.public))

        val signer = JcaContentSignerBuilder("SHA256WithRSAEncryption").build(kp.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

        caCertFile.writeBytes(cert.encoded)
        caKeyFile.writeBytes(kp.private.encoded)
        caCert = cert
        caKey = kp.private
        return cert to kp.private
    }

    fun exportPublicCaPemFile(): File {
        val (cert, _) = ensureRootCa()
        val b64 = android.util.Base64.encodeToString(cert.encoded, android.util.Base64.DEFAULT)
        val pem = "-----BEGIN CERTIFICATE-----\n$b64-----END CERTIFICATE-----\n"
        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(outDir, "NetPulse_Local_CA.crt")
        file.writeText(pem)
        return file
    }

    fun getSslContextForHost(host: String): SSLContext {
        val cleanHost = host.trim().lowercase()
        leafCache[cleanHost]?.let { return it }

        val (rootCert, rootKey) = ensureRootCa()
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }
        val leafKp = kpg.generateKeyPair()
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60L * 60L * 1000L)
        val notAfter = Date(now + 365L * 24L * 60L * 60L * 1000L)
        val issuer = X500Name(rootCert.subjectX500Principal.name)
        val subject = X500Name("CN=$cleanHost")
        val serial = BigInteger(64, SecureRandom()).abs()
        val extUtils = JcaX509ExtensionUtils()

        val isIp = cleanHost.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))
        val san = GeneralNames(
            GeneralName(if (isIp) GeneralName.iPAddress else GeneralName.dNSName, cleanHost)
        )

        val builder = JcaX509v3CertificateBuilder(issuer, serial, notBefore, notAfter, subject, leafKp.public)
            .addExtension(Extension.basicConstraints, true, BasicConstraints(false))
            .addExtension(Extension.subjectAlternativeName, false, san)
            .addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment))
            .addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth))
            .addExtension(Extension.subjectKeyIdentifier, false, extUtils.createSubjectKeyIdentifier(leafKp.public))
            .addExtension(Extension.authorityKeyIdentifier, false, extUtils.createAuthorityKeyIdentifier(rootCert.publicKey))

        val signer = JcaContentSignerBuilder("SHA256WithRSAEncryption").build(rootKey)
        val leafCert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("leaf", leafKp.private, "np".toCharArray(), arrayOf(leafCert, rootCert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, "np".toCharArray())
        }
        val ssl = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, null, SecureRandom())
        }
        if (leafCache.size > 80) leafCache.clear()
        leafCache[cleanHost] = ssl
        return ssl
    }
}
