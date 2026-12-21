package com.wireguard.android.pairing

import com.google.crypto.tink.subtle.Hkdf
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class PairingCryptoTest {
    @Test fun `phone protocol interoperates with TV using independent HKDF library`() {
        val tv=PairingCrypto();val session=PairingCrypto.randomId()
        val peer=KeyPairGenerator.getInstance("EC").apply {initialize(ECGenParameterSpec("secp256r1"))}.generateKeyPair()
        val receiver=KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getUrlDecoder().decode(tv.publicKey)))
        val shared=KeyAgreement.getInstance("ECDH").run {init(peer.private);doPhase(receiver,true);generateSecret()}
        val key=Hkdf.computeHkdf("HmacSha256",shared,session.toByteArray(),"wgkeybot-pair-v1".toByteArray(),32)
        val nonce=ByteArray(12) {it.toByte()};val plain="fixture-TV_key-123456".toByteArray()
        val encrypted=Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce));updateAAD(session.toByteArray());doFinal(plain)
        }
        assertArrayEquals(plain,tv.decrypt(session,PairingCrypto.encode(peer.public.encoded),PairingCrypto.encode(nonce),PairingCrypto.encode(encrypted)))
        tv.clear()
    }
}
