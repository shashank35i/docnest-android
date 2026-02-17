package com.docnest.app

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

object SharePinCrypto {

    data class HashPack(
        val saltB64: String,
        val hashB64: String,
        val algo: String = "SHA-256"
    )

    fun generatePin6(): String {
        val n = SecureRandom().nextInt(1_000_000)
        return n.toString().padStart(6, '0')
    }

    fun hashPin(pin: String): HashPack {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)

        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(saltB64.toByteArray(Charsets.UTF_8))
        digest.update(":".toByteArray(Charsets.UTF_8))
        digest.update(pin.toByteArray(Charsets.UTF_8))
        val hash = digest.digest()
        val hashB64 = Base64.encodeToString(hash, Base64.NO_WRAP)

        return HashPack(saltB64 = saltB64, hashB64 = hashB64)
    }

    fun verifyPin(pin: String, saltB64: String, expectedHashB64: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(saltB64.toByteArray(Charsets.UTF_8))
        digest.update(":".toByteArray(Charsets.UTF_8))
        digest.update(pin.toByteArray(Charsets.UTF_8))
        val actual = digest.digest()
        val actualB64 = Base64.encodeToString(actual, Base64.NO_WRAP)
        return constantTimeEquals(actualB64, expectedHashB64)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var r = 0
        for (i in a.indices) r = r or (a[i].code xor b[i].code)
        return r == 0
    }
}
