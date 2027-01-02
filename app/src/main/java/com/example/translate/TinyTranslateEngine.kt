package com.example.translate

import android.content.Context
import android.util.Log
import com.example.util.SubtitleEntry
import java.io.Closeable

/**
 * On-device subtitle translation with tinytranslate.
 *
 * Two things make this feel like a person talking rather than a dictionary: the
 * model is trained on conversational text, and it takes an explicit register bit
 * — we always pass "informal" — so wording stays everyday instead of turning into
 * formal/bookish sentences. Cue numbers and timestamps are never touched.
 */
class TinyTranslateEngine private constructor(
    private val core: Long,
    private val translator: Long
) : Closeable {

    companion object {
        private const val TAG = "TinyTranslateEngine"

        /** 2 reaches beam search without the latency of the full beam. */
        private const val BEAM = 2

        fun isAvailable(): Boolean = TinyTranslateNative.available

        /** True when the engine and every pack of the pair are in place. */
        fun isReady(context: Context, src: String, tgt: String): Boolean =
            TinyTranslateNative.available &&
                TinyTranslateCatalog.supports(src) &&
                TinyTranslateCatalog.supports(tgt) &&
                TinyTranslateStore.isPairInstalled(context, src, tgt)

        fun load(context: Context, src: String, tgt: String): TinyTranslateEngine {
            if (!TinyTranslateNative.available) {
                throw IllegalStateException("This build has no offline translation engine.")
            }
            val source = TinyTranslateCatalog.normalize(src)
            val target = TinyTranslateCatalog.normalize(tgt)
            if (!TinyTranslateCatalog.supports(source) || !TinyTranslateCatalog.supports(target)) {
                throw IllegalStateException("The offline packs do not include this language.")
            }
            val coreHandle = TinyTranslateNative.nativeCoreLoad(
                TinyTranslateStore.fileFor(context, "core").absolutePath
            )
            if (coreHandle == 0L) {
                throw IllegalStateException(
                    TinyTranslateNative.lastError().ifBlank { "Could not load the shared core." }
                )
            }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            val translatorHandle = TinyTranslateNative.nativeLoad(
                coreHandle,
                TinyTranslateStore.fileFor(context, source).absolutePath,
                TinyTranslateStore.fileFor(context, "${source}_in").absolutePath,
                TinyTranslateStore.fileFor(context, target).absolutePath,
                TinyTranslateStore.fileFor(context, "${target}_out").absolutePath,
                threads
            )
            if (translatorHandle == 0L) {
                TinyTranslateNative.nativeCoreFree(coreHandle)
                throw IllegalStateException(
                    TinyTranslateNative.lastError().ifBlank { "Could not load the language packs." }
                )
            }
            Log.d(TAG, "loaded $source -> $target with $threads threads")
            return TinyTranslateEngine(coreHandle, translatorHandle)
        }

        /**
         * Translates the spoken lines of [subtitles] and keeps cue numbers and
         * timings exactly as they were.
         */
        fun translateSubtitles(
            context: Context,
            subtitles: List<SubtitleEntry>,
            src: String,
            tgt: String,
            onProgress: (Int, Int) -> Unit = { _, _ -> }
        ): List<SubtitleEntry> {
            if (subtitles.isEmpty()) return emptyList()
            load(context, src, tgt).use { engine ->
                val out = ArrayList<SubtitleEntry>(subtitles.size)
                subtitles.forEachIndexed { index, entry ->
                    val text = entry.text.trim()
                    val translated = if (text.isEmpty()) {
                        entry.text
                    } else {
                        engine.translateLine(text) ?: entry.text
                    }
                    out += entry.copy(text = translated)
                    onProgress(index + 1, subtitles.size)
                }
                return out
            }
        }
    }

    /** One line of dialogue; null when the model returned nothing usable. */
    fun translateLine(text: String): String? {
        if (text.isBlank()) return text
        val result = TinyTranslateNative.nativeTranslate(translator, text, BEAM, true)
        if (result.isNullOrBlank()) {
            Log.w(TAG, "empty translation (${TinyTranslateNative.lastError()})")
            return null
        }
        return result.trim()
    }

    override fun close() {
        if (translator != 0L) TinyTranslateNative.nativeFree(translator)
        if (core != 0L) TinyTranslateNative.nativeCoreFree(core)
    }
}
