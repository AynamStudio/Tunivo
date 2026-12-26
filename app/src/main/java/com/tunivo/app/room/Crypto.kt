package com.tunivo.app.room

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object RoomCrypto {
    private val random = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    fun randomHex(bytes: Int): String = hex(randomBytes(bytes))

    fun newCode(): String = "%06d".format(random.nextInt(1_000_000))

    fun newToken(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(16))

    fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            append("0123456789abcdef"[(b.toInt() shr 4) and 0xF])
            append("0123456789abcdef"[b.toInt() and 0xF])
        }
    }

    /** HMAC-SHA256 over the parts joined with `|`, hex encoded. */
    fun hmac(key: ByteArray, vararg parts: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return hex(mac.doFinal(parts.joinToString("|").toByteArray(Charsets.UTF_8)))
    }

    fun hmac(key: String, vararg parts: String): String = hmac(key.toByteArray(Charsets.UTF_8), *parts)

    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    fun sha256Hex(digest: MessageDigest): String = hex(digest.digest())

    fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun fromBase64Url(text: String): ByteArray = Base64.getUrlDecoder().decode(text)
}
