package com.example

import com.example.translate.TinyTranslateCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The download list for a language pair is what the UI counts bytes from, so it
 * has to be exact: core once, then vocabulary/encoder/decoder per direction.
 */
class TinyTranslateCatalogTest {

    @Test
    fun pairNeedsCoreAndFourLanguageFiles() {
        val packs = TinyTranslateCatalog.packsFor("bn", "en")
        assertEquals(
            listOf("core", "bn", "bn_in", "en", "en_out"),
            packs.map { it.key }
        )
        assertEquals("core.ttpack.gz", packs.first().fileName)
        assertEquals("en_out.ttpack.gz", packs.last().fileName)
    }

    @Test
    fun reverseDirectionSwapsEncoderAndDecoder() {
        assertEquals(
            listOf("core", "en", "en_in", "bn", "bn_out"),
            TinyTranslateCatalog.packsFor("en", "bn").map { it.key }
        )
    }

    @Test
    fun sameLanguageNeedsOneVocabularyAndBothDirections() {
        assertEquals(
            listOf("core", "en", "en_in", "en_out"),
            TinyTranslateCatalog.packsFor("en", "en").map { it.key }
        )
    }

    @Test
    fun urlsArePinnedToTheUpstreamCommit() {
        val pack = TinyTranslateCatalog.packsFor("bn", "en").first { it.key == "core" }
        assertTrue(TinyTranslateCatalog.url(pack).contains(TinyTranslateCatalog.REF))
        assertTrue(TinyTranslateCatalog.url(pack).endsWith("/models/core.ttpack.gz"))
    }

    @Test
    fun bengaliIsCoveredAndUnknownCodesAreNot() {
        assertTrue(TinyTranslateCatalog.supports("bn"))
        assertTrue(TinyTranslateCatalog.supports("zh-CN"))
        assertFalse(TinyTranslateCatalog.supports("xx"))
        assertTrue(TinyTranslateCatalog.packsFor("bn", "xx").isEmpty())
    }

    @Test
    fun aPairCostsAboutThirtyFiveMegabytesBeyondTheCore() {
        val pair = TinyTranslateCatalog.approxBytesFor("bn", "en")
        // core 25.4 MB + two vocabularies + one encoder + one decoder
        assertTrue(pair > 45_000_000L)
        assertTrue(pair < 55_000_000L)
    }
}
