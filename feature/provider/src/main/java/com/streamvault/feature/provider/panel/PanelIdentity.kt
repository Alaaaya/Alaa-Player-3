package com.streamvault.feature.provider.panel

import java.security.MessageDigest
import java.security.SecureRandom

/** Scoped device identity. Neither the source ANDROID_ID nor the token may ever be logged. */
class PanelIdentity(val code: String, val token: String) {
    override fun toString(): String = "PanelIdentity(code=$code)"

    /** Code shown to the admin, e.g. ABCD-EFGH-1234. */
    fun displayCode(): String = code.chunked(4).joinToString("-")

    companion object {
        private const val CODE_DOMAIN = "com.alaa.player3.panel.code.v1"
        private const val TOKEN_DOMAIN = "com.alaa.player3.panel.token.v1"
        private val INVALID_IDS = setOf("9774d56d682e549c", "0000000000000000")
        private val HEX16 = Regex("[0-9a-fA-F]{16}")

        /** Same ANDROID_ID (same signing key) always yields the same identity, so reinstall re-registers idempotently. */
        fun fromAndroidId(androidId: String?): PanelIdentity? {
            val id = androidId?.trim()?.lowercase() ?: return null
            if (!HEX16.matches(id) || id in INVALID_IDS) return null
            return PanelIdentity(
                code = digest(CODE_DOMAIN, id).substring(0, 12).uppercase(),
                token = digest(TOKEN_DOMAIN, id)
            )
        }

        /** Fallback when the device exposes no usable ANDROID_ID. Persisted by the caller. */
        fun random(random: SecureRandom = SecureRandom()): PanelIdentity {
            val code = ByteArray(6).also(random::nextBytes)
            val token = ByteArray(32).also(random::nextBytes)
            return PanelIdentity(hex(code).uppercase(), hex(token))
        }

        fun isValid(code: String, token: String) =
            Regex("[0-9A-F]{12}").matches(code) && Regex("[0-9a-f]{64}").matches(token)

        private fun digest(domain: String, id: String): String =
            hex(MessageDigest.getInstance("SHA-256").digest("$domain\u0000$id".toByteArray(Charsets.UTF_8)))

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
