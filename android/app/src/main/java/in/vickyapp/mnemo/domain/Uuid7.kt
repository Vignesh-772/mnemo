package `in`.vickyapp.mnemo.domain

import java.security.SecureRandom
import java.util.Random

/**
 * UUIDv7 (RFC 9562): a 48-bit millisecond timestamp first, so ids sort by creation time.
 * Generated on the device (spec §3); no server ever hands one out.
 */
object Uuid7 {
    private val secureRandom = SecureRandom()

    fun generate(nowMs: Long = System.currentTimeMillis(), random: Random = secureRandom): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        for (i in 0 until 6) bytes[i] = (nowMs ushr (8 * (5 - i))).toByte()
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte() // version 7
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte() // variant 10
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
            "${hex.substring(16, 20)}-${hex.substring(20)}"
    }
}
