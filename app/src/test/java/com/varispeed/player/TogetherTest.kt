package com.varispeed.player

import com.varispeed.player.together.Mqtt
import com.varispeed.player.together.RoomCode
import com.varispeed.player.together.Seal
import com.varispeed.player.together.Sync
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TogetherTest {
    @Test fun roomCodes() {
        val c = RoomCode.make(1)
        assertEquals(c, RoomCode.parse(" " + RoomCode.pretty(c).lowercase()))
        assertEquals(1, RoomCode.relayOf(c))
        assertNull(RoomCode.parse("abc"))
    }

    @Test fun onlyTheRoomKeyOpensMessages() {
        val a = Seal("ABCDEFGH")
        val sealed = a.seal("hello".toByteArray())
        assertArrayEquals("hello".toByteArray(), Seal("ABCDEFGH").open(sealed))
        assertNull(Seal("ABCDEFGJ").open(sealed))
        assertNull(a.open(ByteArray(5)))
    }

    @Test fun mqttPackets() {
        assertArrayEquals(byteArrayOf(0xC1.toByte(), 2), Mqtt.remainingLength(321))
        val p = Mqtt.publish("a/b", byteArrayOf(7, 8))
        assertArrayEquals(byteArrayOf(7, 8), Mqtt.payloadOf(p.copyOfRange(2, p.size)))
    }

    @Test fun drift() {
        assertEquals(1f, Sync.nudge(40, false))
        assertTrue(Sync.nudge(40, true) < 1f)
        assertTrue(Sync.nudge(-300, false) > 1f)
        assertTrue(Sync.nudge(5000, true) >= 0.994f)
        assertEquals(1500L, Sync.target(1000, 10_000, 10_250, 2f, true))
        assertEquals(1000L, Sync.target(1000, 10_000, 10_250, 2f, false))
    }
}
