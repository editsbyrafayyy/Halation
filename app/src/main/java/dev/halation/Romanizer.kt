package dev.halation

import android.icu.text.Transliterator

/**
 * Experimental: writes lyrics that are in another script (Urdu, Hindi,
 * Arabic, ...) in English letters. Common Urdu and Hindi words get the
 * spelling people actually use ("dil", "mohabbat": see RomanWords); the rest
 * goes through Android's letter-by-letter transliteration, so rarer words
 * still come out rough (Urdu script leaves out most short vowels).
 */
object Romanizer {
    // Any script → Latin, then drop accents (ā → a) for an easy read.
    private val toLatin by lazy { Transliterator.getInstance("Any-Latin; Latin-ASCII") }

    private const val NOTE = "Romanised automatically (rough spelling)"

    fun romanize(r: LyricsResult): LyricsResult? = runCatching {
        when (r) {
            is LyricsResult.Synced -> LyricsResult.Synced(romanize(r.lyrics), NOTE, romanized = true)
            is LyricsResult.Plain -> LyricsResult.Plain(r.lines.map(::line), NOTE, romanized = true)
            else -> null
        }
    }.getOrNull()

    private fun romanize(s: SyncedLyrics): SyncedLyrics {
        val lines = ArrayList<String>(s.lines.size)
        val words = ArrayList<List<Word>?>(s.lines.size)
        for (i in s.lines.indices) {
            val text = s.lines[i]
            val w = s.words.getOrNull(i)
            if (w == null) {
                lines += capitalized(line(text)); words += null
                continue
            }
            // Word by word, so each word's timing still points at its new letters.
            val out = StringBuilder()
            val mapped = ArrayList<Word>(w.size)
            var at = 0
            for (word in w) {
                out.append(line(text.substring(at, word.start)))
                val start = out.length
                val first = text.substring(0, word.start).none(Char::isLetter)
                out.append(line(text.substring(word.start, word.end), first))
                mapped += Word(start, out.length, word.ms)
                at = word.end
            }
            out.append(line(text.substring(at)))
            lines += capitalized(out.toString()); words += mapped
        }
        return SyncedLyrics(lines, s.times, words, s.ends)
    }

    /**
     * One line (or part of one): word by word, the usual spelling for common
     * words, otherwise letter by letter. `first`: this text starts the line.
     */
    private fun line(text: String, first: Boolean = true): String {
        val out = StringBuilder()
        var seenWord = !first
        var i = 0
        while (i < text.length) {
            val start = i
            val word = isWordChar(text.codePointAt(i))
            while (i < text.length && isWordChar(text.codePointAt(i)) == word) i += Character.charCount(text.codePointAt(i))
            val part = text.substring(start, i)
            if (!word) { out.append(toLatin.transliterate(part)); continue }
            val known = RomanWords.lookup(part, first = !seenWord)
            seenWord = true
            if (known != null) { out.append(known); continue }
            var t = toLatin.transliterate(part)
            // Hindi: a final consonant isn't followed by the "a" letter-by-letter adds.
            if (RomanWords.dropsFinalA(part) && t.length > 2 && t.endsWith("a")) t = t.dropLast(1)
            out.append(t)
        }
        return out.toString()
    }

    private fun isWordChar(cp: Int) = Character.isLetter(cp) || when (Character.getType(cp)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }

    /** Lines start with a capital, like the rest of the lyrics. (Same length, so word timings still line up.) */
    private fun capitalized(s: String): String {
        val i = s.indexOfFirst(Char::isLetter)
        return if (i < 0 || !s[i].isLowerCase()) s else s.substring(0, i) + s[i].uppercaseChar() + s.substring(i + 1)
    }
}
