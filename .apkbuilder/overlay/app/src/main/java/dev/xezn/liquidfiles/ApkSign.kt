package dev.xezn.liquidfiles

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate

/** يوقع APK بمفتاح ينولد مرة وحدة ويبقى داخل جهازك */
object ApkSign {
    private const val ALIAS = "apk-signer"

    private fun key(): Pair<PrivateKey, X509Certificate> {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(ALIAS)) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .build(),
            )
            generator.generateKeyPair()
        }
        return (store.getKey(ALIAS, null) as PrivateKey) to (store.getCertificate(ALIAS) as X509Certificate)
    }

    fun sign(input: File, output: File) {
        val (private, certificate) = key()
        val signer = ApkSigner.SignerConfig.Builder("CERT", private, listOf(certificate)).build()
        try {
            ApkSigner.Builder(listOf(signer)).setInputApk(input).setOutputApk(output).build().sign()
        } catch (e: Throwable) {
            output.delete()
            throw e
        }
    }
}
