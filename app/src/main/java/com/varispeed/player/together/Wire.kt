package com.varispeed.player.together

import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Room codes: the first character picks the public relay, the rest are random. No look-alike characters. */
object RoomCode {
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    const val LENGTH = 8

    fun make(relay: Int): String {
        val r = SecureRandom()
        return ALPHABET[relay].toString() + String(CharArray(LENGTH - 1) { ALPHABET[r.nextInt(ALPHABET.length)] })
    }

    /** What someone typed, tidied; null when it cannot be a room code. */
    fun parse(typed: String): String? {
        val c = typed.uppercase().filter { it.isLetterOrDigit() }
        return c.takeIf { it.length == LENGTH && it.all { ch -> ch in ALPHABET } }
    }

    fun relayOf(code: String) = ALPHABET.indexOf(code[0]).coerceAtLeast(0)

    fun pretty(code: String) = code.chunked(4).joinToString(" ")
}

/**
 * Everything sent is encrypted with a key that only comes from the room code. The relay's topic is derived the same
 * slow way, so watching the relay does not give a cheap way to guess the code.
 */
class Seal(code: String) {
    private val key: SecretKeySpec
    val topic: String
    private val random = SecureRandom()

    init {
        val spec = PBEKeySpec(code.toCharArray(), "musivar-listen-together".toByteArray(), 60_000, 384)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        key = SecretKeySpec(bytes.copyOfRange(0, 32), "AES")
        topic = bytes.copyOfRange(32, 48).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun seal(plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    /** Null for anything that was not sealed with this room's key. */
    fun open(data: ByteArray): ByteArray? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12))
        c.doFinal(data, 12, data.size - 12)
    }.getOrNull()
}

/** The few MQTT 3.1.1 packets needed: connect, subscribe, publish (QoS 0) and ping. */
object Mqtt {
    fun remainingLength(n: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var x = n
        do {
            var b = x % 128
            x /= 128
            if (x > 0) b = b or 0x80
            out.write(b)
        } while (x > 0)
        return out.toByteArray()
    }

    private fun str(s: String): ByteArray {
        val b = s.toByteArray()
        return byteArrayOf((b.size shr 8).toByte(), b.size.toByte()) + b
    }

    fun packet(first: Int, body: ByteArray): ByteArray = byteArrayOf(first.toByte()) + remainingLength(body.size) + body

    fun connect(clientId: String, keepAliveSec: Int): ByteArray = packet(
        0x10, str("MQTT") + byteArrayOf(4, 2, (keepAliveSec shr 8).toByte(), keepAliveSec.toByte()) + str(clientId),
    )

    fun subscribe(topic: String): ByteArray = packet(0x82, byteArrayOf(0, 1) + str(topic) + byteArrayOf(0))

    fun publish(topic: String, payload: ByteArray): ByteArray = packet(0x30, str(topic) + payload)

    fun ping(): ByteArray = byteArrayOf(0xC0.toByte(), 0)

    /** The message inside a received PUBLISH (QoS 0) body. */
    fun payloadOf(body: ByteArray): ByteArray? {
        if (body.size < 2) return null
        val n = ((body[0].toInt() and 0xff) shl 8) or (body[1].toInt() and 0xff)
        return if (2 + n <= body.size) body.copyOfRange(2 + n, body.size) else null
    }
}

/** How a listener's player follows the host's. */
object Sync {
    /** Further off than this and it is worth jumping. */
    const val SEEK_MS = 600L
    private const val START_MS = 70L
    private const val STOP_MS = 20L
    private const val MAX_NUDGE = 0.006f

    /**
     * Speed factor to close a gap of [driftMs] (positive: this phone is ahead). Small, so the pitch hardly moves,
     * and with a dead zone so it is not changed all the time. [nudging] says whether a correction is already on.
     */
    fun nudge(driftMs: Long, nudging: Boolean): Float {
        val d = kotlin.math.abs(driftMs)
        if (d < STOP_MS || (!nudging && d < START_MS)) return 1f
        val step = (d / 25_000f).coerceIn(0.002f, MAX_NUDGE)
        return if (driftMs > 0) 1f - step else 1f + step
    }

    /** Where the host is now, from a report taken at [sentAt] on the host's clock. */
    fun target(posMs: Long, sentAt: Long, hostNow: Long, rate: Float, playing: Boolean): Long =
        if (playing) posMs + ((hostNow - sentAt).coerceAtLeast(0L) * rate).toLong() else posMs
}
