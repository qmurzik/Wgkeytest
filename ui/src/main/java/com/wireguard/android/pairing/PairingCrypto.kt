package com.wireguard.android.pairing

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Interoperates with the deployed phone page: SPKI/P-256, HKDF-SHA256, AES-256-GCM. */
class PairingCrypto {
    private var pair: KeyPair?=KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val publicKey: String get()=encode(checkNotNull(pair).public.encoded)
    fun clear() { pair=null }
    fun decrypt(session: String,pk: String,nonce: String,ciphertext: String): ByteArray {
        require(session.matches(Regex("[A-Za-z0-9_-]{43}")))
        val local=checkNotNull(pair)
        val remote=KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decode(pk,91,91))) as java.security.interfaces.ECPublicKey
        val own=local.public as java.security.interfaces.ECPublicKey
        require(remote.params.curve==own.params.curve && remote.params.generator==own.params.generator && remote.params.order==own.params.order)
        val shared=KeyAgreement.getInstance("ECDH").run {init(local.private);doPhase(remote,true);generateSecret()}
        val salt=session.toByteArray(Charsets.UTF_8); val prk=hmac(salt,shared)
        val key=hmac(prk,"wgkeybot-pair-v1".toByteArray(Charsets.UTF_8)+byteArrayOf(1))
        try {
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,decode(nonce,12,12)))
                updateAAD(salt); doFinal(decode(ciphertext,17,32784))
            }
        } finally {shared.fill(0);prk.fill(0);key.fill(0)}
    }
    companion object {
        fun randomId(): String=encode(ByteArray(32).also {SecureRandom().nextBytes(it)})
        fun encode(bytes: ByteArray): String=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        private fun decode(text: String,min: Int,max: Int): ByteArray {
            require(text.length<=(max*4+2)/3 && text.matches(Regex("[A-Za-z0-9_-]+")))
            return Base64.getUrlDecoder().decode(text).also {require(it.size in min..max && encode(it)==text)}
        }
        private fun hmac(key: ByteArray,bytes: ByteArray)=Mac.getInstance("HmacSHA256").run {init(SecretKeySpec(key,"HmacSHA256"));doFinal(bytes)}
    }
}
