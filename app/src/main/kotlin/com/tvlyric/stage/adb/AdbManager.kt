package com.tvlyric.stage.adb

import android.content.Context
import android.os.Build
import android.sun.misc.BASE64Encoder
import android.sun.security.provider.X509Factory
import android.sun.security.x509.AlgorithmId
import android.sun.security.x509.CertificateAlgorithmId
import android.sun.security.x509.CertificateExtensions
import android.sun.security.x509.CertificateIssuerName
import android.sun.security.x509.CertificateSerialNumber
import android.sun.security.x509.CertificateSubjectName
import android.sun.security.x509.CertificateValidity
import android.sun.security.x509.CertificateVersion
import android.sun.security.x509.CertificateX509Key
import android.sun.security.x509.KeyIdentifier
import android.sun.security.x509.PrivateKeyUsageExtension
import android.sun.security.x509.SubjectKeyIdentifierExtension
import android.sun.security.x509.X500Name
import android.sun.security.x509.X509CertImpl
import android.sun.security.x509.X509CertInfo
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random
import java.util.concurrent.TimeUnit

class AdbManager private constructor(context: Context) : AbsAdbConnectionManager() {

    private var privateKey: PrivateKey
    private var cert: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        setTimeout(8, TimeUnit.SECONDS)
        val appCtx = context.applicationContext
        val loadedKey = readPrivateKey(appCtx)
        val loadedCert = readCertificate(appCtx)
        if (loadedKey != null && loadedCert != null) {
            privateKey = loadedKey
            cert = loadedCert
        } else {
            val keyPairGenerator = KeyPairGenerator.getInstance("RSA")
            keyPairGenerator.initialize(2048, SecureRandom.getInstance("SHA1PRNG"))
            val keyPair = keyPairGenerator.generateKeyPair()
            val publicKey = keyPair.public
            privateKey = keyPair.private

            val subject = "CN=KTV-TV"
            val algorithmName = "SHA512withRSA"
            val notBefore = Date()
            val tenYearsMs = 10L * 365 * 24 * 3600 * 1000
            val notAfter = Date(System.currentTimeMillis() + tenYearsMs)

            val extensions = CertificateExtensions().apply {
                set(
                    "SubjectKeyIdentifier",
                    SubjectKeyIdentifierExtension(KeyIdentifier(publicKey).identifier)
                )
                set("PrivateKeyUsage", PrivateKeyUsageExtension(notBefore, notAfter))
            }
            val x500Name = X500Name(subject)
            val certInfo = X509CertInfo().apply {
                set("version", CertificateVersion(2))
                set(
                    "serialNumber",
                    CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE)
                )
                set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(algorithmName)))
                set("subject", CertificateSubjectName(x500Name))
                set("key", CertificateX509Key(publicKey))
                set("validity", CertificateValidity(notBefore, notAfter))
                set("issuer", CertificateIssuerName(x500Name))
                set("extensions", extensions)
            }
            val certImpl = X509CertImpl(certInfo)
            certImpl.sign(privateKey, algorithmName)
            cert = certImpl

            writePrivateKey(appCtx, privateKey)
            writeCertificate(appCtx, cert)
        }
    }

    override fun getPrivateKey(): PrivateKey = privateKey

    override fun getCertificate(): Certificate = cert

    override fun getDeviceName(): String = "KTV-TV"

    companion object {
        @Volatile
        private var instance: AdbManager? = null

        fun getInstance(context: Context): AdbManager {
            return instance ?: synchronized(this) {
                instance ?: AdbManager(context).also { instance = it }
            }
        }

        private fun readCertificate(context: Context): Certificate? {
            val file = File(context.filesDir, "adb_cert.pem")
            if (!file.exists()) return null
            return runCatching {
                FileInputStream(file).use {
                    CertificateFactory.getInstance("X.509").generateCertificate(it)
                }
            }.getOrNull()
        }

        private fun writeCertificate(context: Context, cert: Certificate) {
            val file = File(context.filesDir, "adb_cert.pem")
            val encoder = BASE64Encoder()
            FileOutputStream(file).use { os ->
                os.write(X509Factory.BEGIN_CERT.toByteArray(StandardCharsets.UTF_8))
                os.write('\n'.code)
                encoder.encode(cert.encoded, os)
                os.write('\n'.code)
                os.write(X509Factory.END_CERT.toByteArray(StandardCharsets.UTF_8))
            }
        }

        private fun readPrivateKey(context: Context): PrivateKey? {
            val file = File(context.filesDir, "adb_private.key")
            if (!file.exists()) return null
            return runCatching {
                val bytes = file.readBytes()
                val spec = PKCS8EncodedKeySpec(bytes)
                KeyFactory.getInstance("RSA").generatePrivate(spec)
            }.getOrNull()
        }

        private fun writePrivateKey(context: Context, key: PrivateKey) {
            val file = File(context.filesDir, "adb_private.key")
            FileOutputStream(file).use { it.write(key.encoded) }
        }
    }
}
