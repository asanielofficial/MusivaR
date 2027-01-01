package com.varispeed.player

import com.varispeed.player.data.Issue
import com.varispeed.player.data.Song
import com.varispeed.player.data.coverKey
import com.varispeed.player.data.filterTidy
import com.varispeed.player.data.tidyGroups
import com.varispeed.player.online.CoverSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TidyTest {
    private fun song(n: Int, title: String, album: String, albumId: Long, year: Int = 2000) =
        Song(
            id = n.toLong(), path = "/m/$n.mp3", title = title, artist = "A", album = album, albumId = albumId,
            durationMs = 1000, folder = "/m", trackNo = n, dateAdded = 0, albumArtist = "A", year = year, genre = "g",
        )

    private val songs = listOf(
        song(1, "One", "Full", 1), song(2, "Two", "Holes", 2, year = 0), song(3, "Three", "Holes", 2),
        song(4, "Loose", "", 3), song(5, "One", "Other", 4),
    )

    @Test fun listsOnlyProblemsUntilSearched() {
        val all = tidyGroups(songs)
        assertEquals(setOf("Holes", "Loose", "Full", "Other"), filterTidy(all, null, "").map { it.title }.toSet())
        assertEquals(listOf("Holes"), filterTidy(all, Issue.NoYear, "").map { it.title })
        assertEquals(1, filterTidy(all, Issue.NoYear, "")[0].count(Issue.NoYear))
        assertTrue(filterTidy(all, Issue.NoYear, "full").isEmpty())
        assertEquals(listOf("Holes"), filterTidy(all, null, "three").map { it.title })
    }

    @Test fun duplicatesSitTogether() {
        val d = filterTidy(tidyGroups(songs), Issue.Duplicate, "")
        assertEquals(1, d.size)
        assertEquals(2, d[0].songs.size)
    }

    @Test fun missingCover() {
        val g = filterTidy(tidyGroups(songs, setOf(coverKey(songs[1]))), Issue.NoCover, "")
        assertEquals(listOf("Holes"), g.map { it.title })
    }

    @Test fun coverAddresses() {
        val sc = "https://i1.sndcdn.com/artworks-abc-xy-large.jpg"
        assertEquals("https://i1.sndcdn.com/artworks-abc-xy-t300x300.jpg", CoverSearch.thumbUrl(sc))
        assertEquals("https://i1.sndcdn.com/artworks-abc-xy-original.jpg", CoverSearch.fullUrls(sc).first())
        val bc = "https://f4.bcbits.com/img/a123_7.jpg"
        assertEquals("https://f4.bcbits.com/img/a123_10.jpg", CoverSearch.fullUrls(bc).first())
        assertEquals(bc, CoverSearch.fullUrls(bc).last())
        assertEquals("https://x.y/c.png", CoverSearch.fullUrls("http://x.y/c.png").single())
        assertEquals("u", CoverSearch.metaTag("<meta content=\"u\" property=\"og:image\">", "image"))
    }
}
