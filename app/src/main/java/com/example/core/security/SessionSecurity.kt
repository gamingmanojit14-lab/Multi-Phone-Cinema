package com.example.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object SessionSecurity {
    private val secureRandom = SecureRandom()
    const val DEFAULT_SESSION_TTL_MS = 4 * 60 * 60 * 1000L // 4 hours

    fun generateSessionId(): String {
        val bytes = ByteArray(12)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun generateSessionToken(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun generatePin(): String {
        val pinNum = secureRandom.nextInt(900_000) + 100_000
        return pinNum.toString()
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        val aBytes = a.toByteArray(Charsets.UTF_8)
        val bBytes = b.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(aBytes, bBytes)
    }

    fun isExpired(expiresAtEpochMs: Long, nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        return expiresAtEpochMs > 0L && nowEpochMs >= expiresAtEpochMs
    }

    fun validatePin(expectedPin: String, suppliedPin: String): Boolean {
        val cleanExpected = expectedPin.filter { it.isDigit() }
        val cleanSupplied = suppliedPin.filter { it.isDigit() }
        if (cleanExpected.length != 6 || cleanSupplied.length != 6) return false
        return constantTimeEquals(cleanExpected, cleanSupplied)
    }
}
