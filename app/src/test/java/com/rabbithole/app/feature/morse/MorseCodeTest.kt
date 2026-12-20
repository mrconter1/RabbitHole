package com.rabbithole.app.feature.morse

import org.junit.Assert.assertEquals
import org.junit.Test

class MorseCodeTest {

    @Test fun wordsAreUppercasedAndUnknownCharactersDropped() {
        assertEquals(listOf("HELLO,", "WORLD"), MorseCode.words("Hello,  world ©"))
    }

    @Test fun swedishLettersKeepTheirCodesOtherAccentsAreStripped() {
        assertEquals(listOf("ÅÄÖ", "CAFE"), MorseCode.words("åäö café".replace("é", "è")))
        assertEquals(listOf("CAFÉ"), MorseCode.words("café"))
    }

    @Test fun typographicMarksBecomePlainOnes() {
        assertEquals(listOf("A-B", "\"X\"", "IT'S"), MorseCode.words("a–b “x” it’s"))
    }

    @Test fun indexedWordsKeepTheirPlaceOnThePage() {
        // The page highlights word i of the text it gave; a skipped "©" must not shift it.
        assertEquals(listOf(0 to "A", 2 to "B"), MorseCode.indexedWords("a © b"))
    }

    @Test fun standardTimingAtTwentyWpm() {
        val t = MorseCode.timing(20, 20)
        assertEquals(60.0, t.ditMs, 1e-9)
        assertEquals(180.0, t.charGapMs, 1e-9)
        assertEquals(420.0, t.wordGapMs, 1e-9)
    }

    @Test fun effectiveAboveCharSpeedIsClampedToStandard() {
        assertEquals(MorseCode.timing(20, 20), MorseCode.timing(20, 30))
    }

    @Test fun farnsworthGivesTheEffectiveRateForParis() {
        // PARIS + word gap is 50 units at standard spacing: 31 units of letters (tones and
        // inner gaps), 4 letter gaps and 1 word gap. At effective s wpm it takes 60000/s ms.
        val t = MorseCode.timing(25, 10)
        val parisMs = 31 * t.ditMs + 4 * t.charGapMs + t.wordGapMs
        assertEquals(6000.0, parisMs, 1e-6)
    }

    @Test fun elementsForEt() {
        val t = MorseCode.timing(20, 20)
        assertEquals(
            listOf(true to 60.0, false to 180.0, true to 180.0),
            MorseCode.elements("ET", t),
        )
    }

    @Test fun elementsForAHaveADitGapInside() {
        val t = MorseCode.timing(20, 20)
        assertEquals(listOf(true to 60.0, false to 60.0, true to 180.0), MorseCode.elements("A", t))
    }
}
