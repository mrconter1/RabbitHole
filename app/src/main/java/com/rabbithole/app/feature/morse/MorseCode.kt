package com.rabbithole.app.feature.morse

import java.text.Normalizer

/**
 * Pure Morse logic: text to words of codes, and the timing for a character speed with
 * optional Farnsworth spacing. No Android types, so it is unit tested on the JVM.
 */
object MorseCode {

    val TABLE: Map<Char, String> = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".", 'F' to "..-.",
        'G' to "--.", 'H' to "....", 'I' to "..", 'J' to ".---", 'K' to "-.-", 'L' to ".-..",
        'M' to "--", 'N' to "-.", 'O' to "---", 'P' to ".--.", 'Q' to "--.-", 'R' to ".-.",
        'S' to "...", 'T' to "-", 'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-",
        'Y' to "-.--", 'Z' to "--..",
        '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-",
        '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..", '9' to "----.",
        // Swedish and common extended letters keep their own codes.
        'Å' to ".--.-", 'Ä' to ".-.-", 'Ö' to "---.", 'Ü' to "..--", 'É' to "..-..",
        '.' to ".-.-.-", ',' to "--..--", '?' to "..--..", '\'' to ".----.", '!' to "-.-.--",
        '/' to "-..-.", '(' to "-.--.", ')' to "-.--.-", '&' to ".-...", ':' to "---...",
        ';' to "-.-.-.", '=' to "-...-", '+' to ".-.-.", '-' to "-....-", '_' to "..--.-",
        '"' to ".-..-.", '$' to "...-..-", '@' to ".--.-.",
    )

    private val KEEP_ACCENTED = setOf('Å', 'Ä', 'Ö', 'Ü', 'É')

    /** Uppercases, maps typographic marks to plain ones and strips other accents (Ü kept). */
    fun normalizeChar(c: Char): Char? {
        val u = c.uppercaseChar()
        if (u in TABLE) return u
        when (u) {
            '–', '—', '−' -> return '-'
            '“', '”', '„', '«', '»' -> return '"'
            '‘', '’', 'ʼ' -> return '\''
            '[', '{' -> return '('
            ']', '}' -> return ')'
        }
        if (u in KEEP_ACCENTED) return u
        val base = Normalizer.normalize(u.toString(), Normalizer.Form.NFD).firstOrNull() ?: return null
        return if (base in TABLE) base else null
    }

    /** Words of playable characters, in order; characters without a code are dropped. */
    fun words(text: String): List<String> = indexedWords(text).map { it.second }

    /**
     * Like [words], but each word keeps its position among the space-separated words of
     * [text], so the page can highlight the word being played even when words without
     * any code (a lone symbol) are skipped.
     */
    fun indexedWords(text: String): List<Pair<Int, String>> =
        text.split(Regex("\\s+")).withIndex().mapNotNull { (i, raw) ->
            val w = buildString { raw.forEach { c -> normalizeChar(c)?.let(::append) } }
            if (w.isEmpty()) null else i to w
        }

    /** Durations in milliseconds. A gap between the elements of one letter is one dit. */
    data class Timing(val ditMs: Double, val charGapMs: Double, val wordGapMs: Double)

    /**
     * Letters are sent at [charWpm] (PARIS: one dit = 1200 / wpm ms). When
     * [effectiveWpm] is lower, the gaps between letters and words are stretched so the
     * overall rate is [effectiveWpm] (ARRL Farnsworth formula).
     */
    fun timing(charWpm: Int, effectiveWpm: Int): Timing {
        val c = charWpm.coerceIn(5, 60).toDouble()
        val s = effectiveWpm.coerceIn(3, c.toInt()).toDouble()
        val dit = 1200.0 / c
        if (s >= c) return Timing(dit, 3 * dit, 7 * dit)
        val ta = (60.0 * c - 37.2 * s) / (s * c) * 1000.0 // total extra spacing per PARIS, ms
        return Timing(dit, 3 * ta / 19, 7 * ta / 19)
    }

    /**
     * One word as alternating sounds: (true, ms) is a tone, (false, ms) a silence.
     * Ends with the last tone; the caller adds the word gap.
     */
    fun elements(word: String, t: Timing): List<Pair<Boolean, Double>> = buildList {
        word.forEachIndexed { i, ch ->
            val code = TABLE[ch] ?: return@forEachIndexed
            if (i > 0 && isNotEmpty()) add(false to t.charGapMs)
            code.forEachIndexed { j, sym ->
                if (j > 0) add(false to t.ditMs)
                add(true to if (sym == '.') t.ditMs else 3 * t.ditMs)
            }
        }
    }
}
