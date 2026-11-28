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

class WordSyncTest {
    @org.junit.Test fun wordTimingSurvivesTheRoundTrip() {
        val lines = listOf("let it  pour", "on us")
        val words = lines.mapIndexed { i, l ->
            wordRanges(l).mapIndexed { k, r -> Word(r.first, r.last + 1, 1000L * i * 10 + k * 400L) }
        }
        val back = LrcLib.parseLrc(toEnhancedLrc(lines, words))!!
        org.junit.Assert.assertEquals(lines, back.lines)
        org.junit.Assert.assertEquals(listOf(0L, 10_000L), back.times)
        val w = back.words[0]!!
        org.junit.Assert.assertEquals(listOf("let", "it", "pour"), w.map { back.lines[0].substring(it.start, it.end) })
        org.junit.Assert.assertEquals(listOf(0L, 400L, 800L), w.map { it.ms })
        org.junit.Assert.assertTrue(back.hasWordTiming)
    }
}
