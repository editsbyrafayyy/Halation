package dev.halation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RomanWordsTest {
    @Test fun commonUrduWords() {
        assertEquals("dil", RomanWords.lookup("دل", first = false))
        assertEquals("mohabbat", RomanWords.lookup("محبت", first = false))
        assertEquals("nahi", RomanWords.lookup("نہیں", first = false))
    }

    @Test fun urduMainDependsOnPlace() {
        assertEquals("main", RomanWords.lookup("میں", first = true))
        assertEquals("mein", RomanWords.lookup("میں", first = false))
    }

    @Test fun arabicLookAlikeLettersStillMatch() {
        // Arabic yeh (U+064A) instead of Urdu yeh, and short-vowel marks.
        assertEquals("nahi", RomanWords.lookup("نہيں", first = false))
        assertEquals("dil", RomanWords.lookup("دِل", first = false))
    }

    @Test fun hindiSpellingVariants() {
        assertEquals("zindagi", RomanWords.lookup("ज़िंदगी", first = false))
        assertEquals("zindagi", RomanWords.lookup("जिंदगी", first = false))  // without the nukta
        assertEquals("hoon", RomanWords.lookup("हूं", first = false))       // anusvara instead of chandrabindu
        assertEquals("mein", RomanWords.lookup("में", first = true))         // Hindi spells "in" differently
    }

    @Test fun unknownWords() {
        assertNull(RomanWords.lookup("کتابخانہ", first = false))
        assertNull(RomanWords.lookup("hello", first = false))
    }

    @Test fun finalSchwa() {
        assertTrue(RomanWords.dropsFinalA("कमल"))   // ends in a consonant
        assertFalse(RomanWords.dropsFinalA("दुनिया")) // ends in a vowel sign
        assertFalse(RomanWords.dropsFinalA("دل"))     // not Hindi
    }
}
