package com.sayonara.app.backend

import kotlin.random.Random

/** UUIDv7: 48-bit millisecond timestamp followed by random bits. */
object Ids {
    fun newId(nowMillis: Long = System.currentTimeMillis(), random: Random = Random.Default): String {
        val bytes = ByteArray(16)
        bytes[0] = (nowMillis ushr 40).toByte()
        bytes[1] = (nowMillis ushr 32).toByte()
        bytes[2] = (nowMillis ushr 24).toByte()
        bytes[3] = (nowMillis ushr 16).toByte()
        bytes[4] = (nowMillis ushr 8).toByte()
        bytes[5] = nowMillis.toByte()
        val randomBytes = random.nextBytes(10)
        randomBytes.copyInto(bytes, 6)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        return buildString(36) {
            bytes.forEachIndexed { index, byte ->
                if (index == 4 || index == 6 || index == 8 || index == 10) append('-')
                append(HexDigits[(byte.toInt() ushr 4) and 0x0F])
                append(HexDigits[byte.toInt() and 0x0F])
            }
        }
    }

    private const val HexDigits = "0123456789abcdef"
}

object Time {
    fun nowIso(): String = java.time.Instant.now().toString()

    fun iso(millis: Long): String = java.time.Instant.ofEpochMilli(millis).toString()

    fun parseIso(value: String): java.time.Instant? =
        runCatching { java.time.Instant.parse(value) }.getOrNull()
}
