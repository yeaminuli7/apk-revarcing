package com.example.asr

import android.content.Context
import android.util.Log
import com.example.util.SubtitleEntry
import org.json.JSONArray
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One decoded piece of speech with its position in the recording. */
data class AsrSegment(val startSeconds: Double, val endSeconds: Double, val text: String)

/**
 * Offline transcription with the tinyasr engine: a downloaded INT4 Zipformer pack
 * plus the Silero VAD, both fed 16 kHz mono PCM straight from the WAV the app
 * already extracts. Fully on device — no key, no network, nothing uploaded.
 */
class TinyAsrEngine private constructor(
    private val models: Long,
    private val pack: String,
    val languages: List<String>
) : Closeable {

    companion object {
        private const val TAG = "TinyAsrEngine"
        private const val SAMPLE_RATE = 16_000
        private const val BEAM = 4

        fun isAvailable(): Boolean = TinyAsrNative.available

        /** True when the engine and both model files are in place for [pack]. */
        fun isReady(context: Context, pack: String): Boolean =
            TinyAsrNative.available &&
                TinyAsrStore.isPackInstalled(context, pack) &&
                TinyAsrStore.vadFile(context).isFile

        fun load(context: Context, pack: String): TinyAsrEngine {
            if (!TinyAsrNative.available) {
                throw IllegalStateException("This build has no offline engine.")
            }
            val model = TinyAsrStore.modelFile(context, pack)
            val vad = TinyAsrStore.vadFile(context)
            if (!model.isFile || model.length() < 1_048_576L) {
                throw IllegalStateException("The offline model is not downloaded yet.")
            }
            val handle = TinyAsrNative.nativeLoad(model.absolutePath, vad.absolutePath)
            if (handle == 0L) {
                throw IllegalStateException(
                    TinyAsrNative.lastError().ifBlank { "Could not load the offline model." }
                )
            }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            TinyAsrNative.nativeSetThreads(handle, threads)
            val para = TinyAsrStore.paraFile(context)
            if (para.isFile) {
                TinyAsrNative.nativeSetPara(handle, para.absolutePath)
            }
            val langs = TinyAsrNative.nativeLangs(handle)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            Log.d(TAG, "loaded pack $pack, languages=$langs, threads=$threads")
            return TinyAsrEngine(handle, pack, langs)
        }

        /** Merges engine pieces into subtitle lines of a readable length. */
        fun toSubtitleEntries(segments: List<AsrSegment>): List<SubtitleEntry> {
            val cues = mutableListOf<SubtitleEntry>()
            val builder = StringBuilder()
            var start = -1.0
            var end = 0.0

            fun flush() {
                val text = builder.toString().trim()
                if (text.isNotEmpty() && start >= 0.0) {
                    val startMs = (start * 1000).toLong().coerceAtLeast(0L)
                    var endMs = (end * 1000).toLong()
                    if (endMs <= startMs) endMs = startMs + 900L
                    cues += SubtitleEntry(cues.size + 1, startMs, endMs, text)
                }
                builder.setLength(0)
                start = -1.0
                end = 0.0
            }

            for (segment in segments) {
                val text = segment.text.replace('\n', ' ').trim()
                if (text.isEmpty()) continue
                if (start < 0.0) start = segment.startSeconds
                if (builder.isNotEmpty()) builder.append(' ')
                builder.append(text)
                end = maxOf(end, segment.endSeconds)
                val sentenceEnd = text.lastOrNull()?.let { it in ".!?।。？！" } == true
                if (sentenceEnd || end - start >= 6.0 || builder.length >= 84) flush()
            }
            flush()
            return cues
        }

        /** Offset of the PCM payload inside a RIFF/WAVE file. */
        private fun wavDataOffset(file: File): Long {
            FileInputStream(file).use { input ->
                val header = ByteArray(12)
                if (readFully(input, header) < 12) return 0L
                if (String(header, 0, 4) != "RIFF" || String(header, 8, 4) != "WAVE") return 0L
                var offset = 12L
                val chunkHeader = ByteArray(8)
                while (true) {
                    if (readFully(input, chunkHeader) < 8) return 0L
                    val id = String(chunkHeader, 0, 4)
                    val size = ByteBuffer.wrap(chunkHeader, 4, 4)
                        .order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    if (id == "data") return offset + 8
                    offset += 8 + size + (size and 1L)
                    input.channel.position(offset)
                }
            }
        }

        private fun readFully(input: InputStream, buffer: ByteArray): Int {
            var total = 0
            while (total < buffer.size) {
                val read = input.read(buffer, total, buffer.size - total)
                if (read <= 0) break
                total += read
            }
            return total
        }
    }

    /**
     * Transcribes [wav] (16 kHz, mono, 16-bit) in [language]. [onProgress] gets the
     * fraction of the audio already decoded and the number of pieces so far.
     */
    fun transcribe(
        wav: File,
        language: String,
        onProgress: (Float, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): List<AsrSegment> {
        val code = languages.firstOrNull { it.equals(language, ignoreCase = true) }
            ?: throw IllegalStateException(
                "This model does not know '$language' (it has ${languages.joinToString(", ")})."
            )

        val handle = TinyAsrNative.nativeFileNew(models, code, BEAM)
        if (handle == 0L) {
            throw IllegalStateException(
                TinyAsrNative.lastError().ifBlank { "Could not start the recogniser." }
            )
        }

        val segments = mutableListOf<AsrSegment>()
        var finished = false
        try {
            val dataOffset = wavDataOffset(wav)
            val totalBytes = (wav.length() - dataOffset).coerceAtLeast(0L)
            FileInputStream(wav).use { input ->
                input.channel.position(dataOffset)
                val buffer = ByteArray(SAMPLE_RATE * 2 * 2) // two seconds of s16le
                val samples = FloatArray(buffer.size / 2)
                var processed = 0L
                while (!isCancelled()) {
                    val read = readFully(input, buffer)
                    if (read < 2) break
                    val count = read / 2
                    val view = ByteBuffer.wrap(buffer, 0, read).order(ByteOrder.LITTLE_ENDIAN)
                    for (index in 0 until count) {
                        samples[index] = view.short / 32768f
                    }
                    TinyAsrNative.nativeFilePush(handle, samples, 0, count)
                    drain(handle, segments)
                    processed += read.toLong()
                    onProgress(
                        if (totalBytes > 0) (processed.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f,
                        segments.size
                    )
                }
            }
            if (!isCancelled()) {
                TinyAsrNative.nativeFileFinish(handle)
                finished = true
                drain(handle, segments)
            }
        } finally {
            TinyAsrNative.nativeFileFree(handle)
            if (!finished) Log.d(TAG, "recognition stopped early after ${segments.size} pieces")
        }
        return segments
    }

    /** Drains every piece the engine is ready to hand over. */
    private fun drain(handle: Long, into: MutableList<AsrSegment>) {
        while (true) {
            val json = TinyAsrNative.nativeFileNext(handle) ?: break
            collect(json, into)
        }
    }

    private fun collect(json: String?, into: MutableList<AsrSegment>) {
        if (json.isNullOrBlank()) return
        try {
            val array = JSONArray(json)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val text = item.optString("text", "").trim()
                if (text.isEmpty()) continue
                into += AsrSegment(
                    startSeconds = item.optDouble("start", 0.0),
                    endSeconds = item.optDouble("end", 0.0),
                    text = text
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "unreadable piece from the engine: ${t.message}")
        }
    }

    override fun close() {
        TinyAsrNative.nativeFree(models)
    }

    val packName: String get() = pack
}
