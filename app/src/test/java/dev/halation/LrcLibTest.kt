package dev.halation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LrcLibTest {
    @Test fun parsesBasicLines() {
        val l = LrcLib.parseLrc("[00:01.50] first\n[00:04.00]second\n")!!
        assertEquals(listOf("first", "second"), l.lines)
        assertEquals(listOf(1500L, 4000L), l.times)
    }

    @Test fun multipleStampsRepeatTheLineAndSort() {
        val l = LrcLib.parseLrc("[00:10.00][00:02.00]chorus\n[00:05.00]verse")!!
        assertEquals(listOf("chorus", "verse", "chorus"), l.lines)
        assertEquals(listOf(2000L, 5000L, 10000L), l.times)
    }

    @Test fun skipsEmptyLinesAndMetadata() {
        val l = LrcLib.parseLrc("[ar: Someone]\n[00:01.00]\n[00:02.00] words\n\n")!!
        assertEquals(listOf("words"), l.lines)
    }

    @Test fun appliesOffsetAndStripsWordStamps() {
        val l = LrcLib.parseLrc("[offset:+500]\n[00:03.00]<00:03.00>a <00:03.50>b")!!
        assertEquals(listOf("a b"), l.lines)
        assertEquals(listOf(2500L), l.times)
    }

    @Test fun minutesBeyondNinetyNine() {
        assertEquals(listOf(6_000_000L), LrcLib.parseLrc("[100:00.00]late")!!.times)
    }

    @Test fun nothingTimedIsNull() {
        assertNull(LrcLib.parseLrc("just text\n"))
    }

    @Test fun cleansTitles() {
        assertEquals("Song", LrcLib.cleanTitle("Song - Remastered 2011"))
        assertEquals("Song", LrcLib.cleanTitle("Song (feat. Someone)"))
        assertEquals("Song", LrcLib.cleanTitle("Song [ft. A & B] - Live"))
        assertEquals("Plain", LrcLib.cleanTitle("Plain"))
    }

    @Test fun parsesLyricsfileWordTiming() {
        val yaml = """
            version: '1.0'
            metadata:
              title: T
              duration_ms: 1000
            lines:
            - text: it's a test
              start_ms: 1000
              end_ms: 2500
              words:
              - text: 'it''s '
                start_ms: 1000
              - text: 'a '
                start_ms: 1400
              - text: test
                start_ms: 1600
            - text: second
              start_ms: 3000
              end_ms: 3600
              words:
              - text: second
                start_ms: 3000
            plain: |
              it's a test
        """.trimIndent()
        val l = LrcLib.parseLyricsfile(yaml)!!
        assertEquals(listOf("it's a test", "second"), l.lines)
        assertEquals(listOf(1000L, 3000L), l.times)
        assertEquals(listOf(2500L, 3600L), l.ends)
        val w = l.words[0]!!
        assertEquals(listOf(0 to 4, 5 to 6, 7 to 11), w.map { it.start to it.end })
        assertEquals(listOf(1000L, 1400L, 1600L), w.map { it.ms })
    }

    @Test fun latinCheck() {
        assertEquals(true, LrcLib.isLatinText("Tum hi ho, ab tum hi ho"))   // Roman Urdu
        assertEquals(true, LrcLib.isLatinText("Café — naïve résumé"))
        assertEquals(false, LrcLib.isLatinText("تم ہی ہو"))                  // Urdu script
        assertEquals(false, LrcLib.isLatinText("तुम ही हो"))                 // Devanagari
        assertEquals(true, LrcLib.isLatinText("♪ 123 ..."))                 // no letters
    }

    @Test fun estimatedWordsShareTheLine() {
        val w = estimateWords("ab cdef", 1000, 2000)
        assertEquals(listOf(0 to 2, 3 to 7), w.map { it.start to it.end })
        assertEquals(1000L, w[0].ms)
        assert(w[1].ms in 1001..1999)
    }

    @Test fun sungCharsProgresses() {
        val w = listOf(Word(0, 2, 1000), Word(3, 7, 2000))
        assertEquals(-1f, sungChars(w, 3000, 7, 500), 0f)    // before
        assertEquals(1f, sungChars(w, 3000, 7, 1500), 0.01f) // halfway through "ab"
        assertEquals(5f, sungChars(w, 3000, 7, 2500), 0.01f) // halfway through "cdef"
        assertEquals(7f, sungChars(w, 3000, 7, 3500), 0f)    // done
    }
}
