package com.example

import com.example.asr.AsrCatalog
import com.example.asr.AsrSegment
import com.example.asr.TinyAsrEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the offline (tinyasr) language catalogue and the cue merging, so a
 * broken model table cannot ship: every offered language must point at a real
 * pack, and every pack has to be reachable from the list.
 */
class TinyAsrTest {

    @Test
    fun everyLanguagePointsAtAKnownPack() {
        val packNames = AsrCatalog.packs.map { it.name }.toSet()
        assertTrue(AsrCatalog.languages.size >= 20)
        for (language in AsrCatalog.languages) {
            assertTrue(
                "${language.code} -> ${language.pack}",
                language.pack in packNames
            )
            assertNotNull("pack for ${language.code}", AsrCatalog.packForLanguage(language.code))
        }
    }

    @Test
    fun everyPackIsUsedAndCarriesItsLanguages() {
        val used = AsrCatalog.languages.map { it.pack }.toSet()
        for (pack in AsrCatalog.packs) {
            assertTrue("unused pack ${pack.name}", pack.name in used)
            assertTrue("${pack.name} has no languages", pack.languages.isNotEmpty())
            assertTrue("${pack.name} is suspiciously small", pack.compressedBytes > 20L * 1024 * 1024)
            assertTrue(
                "${pack.name} languages must include the offered ones",
                pack.languages.any { code -> AsrCatalog.languages.any { it.code == code && it.pack == pack.name } }
            )
        }
    }

    @Test
    fun bengaliAndEnglishHaveModels() {
        assertEquals("bn", AsrCatalog.packForLanguage("bn")?.name)
        assertEquals("en-es-it-pt", AsrCatalog.packForLanguage("en")?.name)
        assertEquals("hi-mr-ur", AsrCatalog.packForLanguage("hi")?.name)
    }

    @Test
    fun theEngineAndModelsArePinnedTogether() {
        assertTrue(AsrCatalog.TINYASR_COMMIT.matches(Regex("[0-9a-f]{40}")))
        assertTrue(AsrCatalog.VAD_URL.contains(AsrCatalog.TINYASR_COMMIT))
        for (pack in AsrCatalog.packs) {
            assertTrue(AsrCatalog.urlFor(pack).contains(AsrCatalog.TINYASR_COMMIT))
            assertTrue(AsrCatalog.urlFor(pack).endsWith(".tzf.gz"))
        }
    }

    @Test
    fun piecesBecomeReadableSubtitleLines() {
        val segments = listOf(
            AsrSegment(0.0, 1.2, "Hello there"),
            AsrSegment(1.2, 2.4, "this is BalaSpeak."),
            AsrSegment(2.4, 3.1, "আমি বাংলায় কথা বলি"),
            AsrSegment(3.1, 5.0, "এবং ইংরেজিতেও।")
        )
        val entries = TinyAsrEngine.toSubtitleEntries(segments)

        // Two sentences -> two cues, never one endless line.
        assertEquals(2, entries.size)
        assertEquals(1, entries[0].index)
        assertEquals(0L, entries[0].startTimeMs)
        assertEquals("Hello there this is BalaSpeak.", entries[0].text)
        assertEquals(2400L, entries[0].endTimeMs)
        assertEquals(2, entries[1].index)
        assertEquals(2400L, entries[1].startTimeMs)   // a cue starts at its first word
        assertEquals(5000L, entries[1].endTimeMs)
        assertTrue(entries[1].text.contains("বাংলায়"))
    }

    @Test
    fun longSpeechIsSplitAndEmptyPiecesSkipped() {
        val segments = buildList {
            add(AsrSegment(0.0, 0.5, "   "))
            var time = 0.5
            repeat(60) {
                add(AsrSegment(time, time + 0.4, "word"))
                time += 0.4
            }
        }
        val entries = TinyAsrEngine.toSubtitleEntries(segments)
        assertTrue("expected several cues", entries.size >= 2)
        for (entry in entries) {
            assertTrue(entry.text.isNotBlank())
            assertTrue("cue ${entry.index} ends before it starts", entry.endTimeMs > entry.startTimeMs)
            assertTrue(entry.text.length <= 120)
        }
        assertTrue(entries.zipWithNext().all { (first, second) -> second.startTimeMs >= first.startTimeMs })
    }
}
