package com.varispeed.player.online

import com.varispeed.player.data.Song
import com.varispeed.player.data.normalizeForSearch
import kotlin.math.abs
import kotlin.math.max

/** A song and the release track it was paired with (null when nothing fits). */
class TrackMatch(val song: Song, val track: RTrack?, val score: Float)

object Matcher {
    private fun norm(s: String) = normalizeForSearch(s).replace(Regex("\\s+"), " ").trim()

    /** 0..1, 1 = identical after normalising. */
    private fun similarity(a: String, b: String): Float {
        val x = norm(a); val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return 0f
        if (x == y) return 1f
        val d = Array(2) { IntArray(y.length + 1) }
        for (j in 0..y.length) d[0][j] = j
        for (i in 1..x.length) {
            val cur = i % 2; val prev = 1 - cur
            d[cur][0] = i
            for (j in 1..y.length) {
                val cost = if (x[i - 1] == y[j - 1]) 0 else 1
                d[cur][j] = minOf(d[prev][j] + 1, d[cur][j - 1] + 1, d[prev][j - 1] + cost)
            }
        }
        return 1f - d[x.length % 2][y.length].toFloat() / max(x.length, y.length)
    }

    private fun score(song: Song, t: RTrack, multiDisc: Boolean): Float {
        val title = similarity(song.title, t.title)
        val numberOk = song.trackNo > 0 && song.trackNo == t.number && (!multiDisc || song.disc == 0 || song.disc == t.disc)
        var s = title * 0.6f + (if (numberOk) 0.25f else 0f)
        if (t.lengthMs > 0 && song.durationMs > 0) {
            val diff = abs(song.durationMs - t.lengthMs)
            s += when { diff <= 3_000 -> 0.15f; diff > 15_000 -> -0.15f; else -> 0f }
        }
        return s
    }

    /** Pairs each song with its best, unused track; pairs scoring under 0.4 are left unmatched. */
    fun match(songs: List<Song>, info: ReleaseInfo): List<TrackMatch> {
        val multiDisc = info.tracks.any { it.disc > 1 }
        val pairs = ArrayList<Triple<Int, Int, Float>>()
        for (i in songs.indices) for (j in info.tracks.indices) pairs.add(Triple(i, j, score(songs[i], info.tracks[j], multiDisc)))
        pairs.sortByDescending { it.third }
        val songTaken = BooleanArray(songs.size)
        val trackTaken = BooleanArray(info.tracks.size)
        val result = arrayOfNulls<TrackMatch>(songs.size)
        for ((i, j, s) in pairs) {
            if (s < 0.4f) break
            if (songTaken[i] || trackTaken[j]) continue
            songTaken[i] = true; trackTaken[j] = true
            result[i] = TrackMatch(songs[i], info.tracks[j], s)
        }
        return songs.indices.map { result[it] ?: TrackMatch(songs[it], null, 0f) }
    }

    /** Share of the album that was matched, weighted by how good the matches are (0..1). */
    fun confidence(matches: List<TrackMatch>): Float =
        if (matches.isEmpty()) 0f else matches.sumOf { (if (it.track != null) it.score.coerceAtMost(1f) else 0f).toDouble() }.toFloat() / matches.size
}
