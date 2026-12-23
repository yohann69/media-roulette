package com.yohann69.mediaroulette.crypto

import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import com.google.crypto.tink.subtle.XChaCha20Poly1305
import java.security.SecureRandom
import java.util.Base64

/**
 * End-to-end encryption of a room's media. Byte-for-byte compatible with the iOS app
 * (frontend/utils/e2e.ts): players on both kinds of phones share the same games.
 */
object RoomCrypto {
    private val MAGIC = "MRE1".toByteArray()
    private val FILE_AAD = "media-roulette:file:v1".toByteArray()
    private val SEAL_INFO = "media-roulette:room-key:v1".toByteArray()
    private const val KEY_BYTES = 32

    class KeyPair(val secret: ByteArray, val public: ByteArray) {
        val publicBase64: String get() = Base64.getEncoder().encodeToString(public)
    }

    fun newKeyPair(): KeyPair {
        val secret = X25519.generatePrivateKey()
        return KeyPair(secret, X25519.publicFromPrivate(secret))
    }

    fun newRoomKey(): ByteArray = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }

    /** Seals the room key so that only the owner of [theirPublicBase64] can read it. */
    fun sealRoomKey(roomKey: ByteArray, theirPublicBase64: String, mine: KeyPair): String =
        Base64.getEncoder().encodeToString(XChaCha20Poly1305(sharedKey(theirPublicBase64, mine)).encrypt(roomKey, ByteArray(0)))

    fun openRoomKey(sealed: String, senderPublicBase64: String, mine: KeyPair): ByteArray =
        XChaCha20Poly1305(sharedKey(senderPublicBase64, mine)).decrypt(Base64.getDecoder().decode(sealed), ByteArray(0))
            .also { require(it.size == KEY_BYTES) { "Bad room key" } }

    fun encryptMedia(plain: ByteArray, roomKey: ByteArray): ByteArray =
        MAGIC + XChaCha20Poly1305(roomKey).encrypt(plain, FILE_AAD)

    fun decryptMedia(data: ByteArray, roomKey: ByteArray): ByteArray {
        require(data.size > MAGIC.size && MAGIC.indices.all { data[it] == MAGIC[it] }) { "Not an encrypted game file" }
        return XChaCha20Poly1305(roomKey).decrypt(data.copyOfRange(MAGIC.size, data.size), FILE_AAD)
    }

    private fun sharedKey(theirPublicBase64: String, mine: KeyPair): ByteArray {
        val secret = X25519.computeSharedSecret(mine.secret, Base64.getDecoder().decode(theirPublicBase64))
        return Hkdf.computeHkdf("HMACSHA256", secret, ByteArray(0), SEAL_INFO, KEY_BYTES)
    }
}
