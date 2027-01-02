package com.varispeed.player

import com.varispeed.player.scrobble.ScrobbleRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrobbleTest {
    @Test fun whenASongCounts() {
        assertFalse(ScrobbleRules.counts(30_000, 30_000))
        assertFalse(ScrobbleRules.counts(99_000, 200_000))
        assertTrue(ScrobbleRules.counts(100_000, 200_000))
        assertTrue(ScrobbleRules.counts(240_000, 3_600_000))
        assertFalse(ScrobbleRules.counts(200_000, 0))
    }

    @Test fun lastFmSignature() {
        // md5("api_keyKmethodauth.getTokenS"), computed separately.
        assertEquals("6853c6d6f1ccd87e06f779211e32567c", ScrobbleRules.signature(mapOf("method" to "auth.getToken", "format" to "json", "api_key" to "K"), "S"))
    }
}
