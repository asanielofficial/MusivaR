package com.varispeed.player.scrobble

import java.security.MessageDigest

/** The parts of scrobbling that don't need Android, so they can be tested. */
object ScrobbleRules {
    /**
     * Last.fm's rule, which ListenBrainz shares: the song is longer than 30 s and half of it, or 4 minutes, has been heard.
     * [heardMs] is measured in the song's own time, so it doesn't depend on the varispeed rate. An unknown length (0) needs 4 minutes.
     */
    fun counts(heardMs: Long, durationMs: Long): Boolean = when {
        durationMs in 1..30_000 -> false
        durationMs <= 0 -> heardMs >= 240_000
        else -> heardMs >= minOf(durationMs / 2, 240_000)
    }

    /** Last.fm request signature: every parameter as name+value, sorted by name, then the shared secret, as MD5. */
    fun signature(params: Map<String, String>, secret: String): String {
        val text = params.entries.filter { it.key != "format" }.sortedBy { it.key }.joinToString("") { it.key + it.value } + secret
        return MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
