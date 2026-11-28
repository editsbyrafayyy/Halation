package dev.halation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class SyncTest {
    @Test fun lrcRoundTrips() {
        val lines = listOf("First line", "Second line", "Third")
        val times = listOf(1_230L, 65_400L, 125_990L)
        val lrc = toLrc(lines, times)
        assertTrue(lrc.startsWith("[00:01.23]First line\n[01:05.40]Second line"))
        val back = LrcLib.parseLrc(lrc)!!
        assertEquals(lines, back.lines)
        assertEquals(times, back.times)
    }

    @Test fun solvesAnEasyChallenge() = runBlocking {
        val target = "0fff" + "f".repeat(60)  // first 4 bits zero: ~16 tries
        val nonce = LrcPublish.solve("abc", target)
        val hash = MessageDigest.getInstance("SHA-256").digest("abc$nonce".toByteArray())
        assertTrue((hash[0].toInt() and 0xF0) == 0)
        // And it's the first one that works.
        for (n in 0 until nonce) {
            val h = MessageDigest.getInstance("SHA-256").digest("abc$n".toByteArray())
            assertTrue((h[0].toInt() and 0xF0) != 0)
        }
    }
}
