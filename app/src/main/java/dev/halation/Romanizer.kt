package dev.halation

import android.icu.text.Transliterator

/**
 * Experimental: writes lyrics that are in another script (Urdu, Hindi,
 * Arabic, ...) in English letters, using Android's built-in transliteration.
 * It's a letter-by-letter conversion, not how people actually write Roman Urdu
 * (Urdu script often leaves out short vowels), so expect rough spellings.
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
                lines += line(text); words += null
                continue
            }
            // Word by word, so each word's timing still points at its new letters.
            val out = StringBuilder()
            val mapped = ArrayList<Word>(w.size)
            var at = 0
            for (word in w) {
                out.append(line(text.substring(at, word.start)))
                val start = out.length
                out.append(line(text.substring(word.start, word.end)))
                mapped += Word(start, out.length, word.ms)
                at = word.end
            }
            out.append(line(text.substring(at)))
            lines += out.toString(); words += mapped
        }
        return SyncedLyrics(lines, s.times, words, s.ends)
    }

    private fun line(text: String) = toLatin.transliterate(text)
}
