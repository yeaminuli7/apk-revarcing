package com.example.asr

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Progress of one offline-model download. [key] is a pack name ("bn") or one of
 * the two shared files ("shared:vad", "shared:par").
 */
data class AsrDownload(
    val key: String,
    val label: String,
    val progress: Float = 0f,
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    val done: Boolean = false,
    val error: String? = null
)

/**
 * Stores the tinyasr models under files/tinyasr and downloads them straight from
 * the upstream repository. Models are checked after decompression, and a failed
 * download never leaves a half-written model behind.
 */
object TinyAsrStore {

    private const val TAG_PREFIX = "shared:"
    private val SHARED_VAD = TAG_PREFIX + "vad"
    private val SHARED_PAR = TAG_PREFIX + "par"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val _downloads = MutableStateFlow<Map<String, AsrDownload>>(emptyMap())
    val downloads: StateFlow<Map<String, AsrDownload>> = _downloads.asStateFlow()

    /** Local engine version, shown in the UI ("TinyASR v10"). */
    val engineVersion: Int get() = TinyAsrNative.version()

    fun dir(context: Context): File = File(context.filesDir, "tinyasr").apply { mkdirs() }

    fun modelFile(context: Context, pack: String): File = File(dir(context), "$pack.tzf")

    fun vadFile(context: Context): File = File(dir(context), AsrCatalog.VAD_FILE_NAME)

    fun paraFile(context: Context): File = File(dir(context), AsrCatalog.PARA_FILE_NAME)

    fun isPackInstalled(context: Context, pack: String): Boolean {
        val file = modelFile(context, pack)
        return file.isFile && file.length() > 1_048_576L
    }

    fun installedPacks(context: Context): Set<String> =
        AsrCatalog.packs.map { it.name }.filter { isPackInstalled(context, it) }.toSet()

    fun installedLanguages(context: Context): Set<String> {
        val packs = installedPacks(context)
        return AsrCatalog.languages.filter { it.pack in packs }.map { it.code }.toSet()
    }

    /** Bytes on disk used by downloaded models. */
    fun usedBytes(context: Context): Long {
        val files = dir(context).listFiles() ?: return 0L
        return files.filter { it.isFile }.sumOf { it.length() }
    }

    fun deletePack(context: Context, pack: String) {
        modelFile(context, pack).delete()
        _downloads.value = _downloads.value - pack
    }

    /** Removes every downloaded model (the shared VAD/paragraph files too). */
    fun deleteAll(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        _downloads.value = emptyMap()
    }

    private fun update(download: AsrDownload) {
        _downloads.value = _downloads.value + (download.key to download)
    }

    private fun clear(key: String) {
        _downloads.value = _downloads.value - key
    }

    /**
     * Downloads the pack for [pack] (plus the shared VAD/paragraph models when they
     * are missing). Safe to call from a coroutine; progress goes to [downloads].
     */
    suspend fun downloadPack(context: Context, pack: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val spec = AsrCatalog.packs.firstOrNull { it.name == pack }
                ?: return@withContext Result.failure(IllegalArgumentException("unknown pack"))
            try {
                ensureShared(context)
                if (isPackInstalled(context, pack)) {
                    update(AsrDownload(pack, spec.name, 1f, done = true))
                    return@withContext Result.success(Unit)
                }
                requireSpace(context, spec.compressedBytes)

                val target = modelFile(context, pack)
                val label = spec.languages.joinToString("/") { it.uppercase() }
                fetch(
                    url = AsrCatalog.urlFor(spec),
                    key = pack,
                    label = "$label model",
                    expectedBytes = spec.compressedBytes
                ) { input, expected ->
                    gunzipTo(input, target, pack, label, expected)
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                val message = t.message ?: t::class.java.simpleName
                update(
                    AsrDownload(pack, spec.name, done = false, error = message)
                )
                Result.failure(t)
            }
        }

    /** Silero VAD (required) and the paragraph model (optional, best effort). */
    private suspend fun ensureShared(context: Context) {
        val vad = vadFile(context)
        if (!(vad.isFile && vad.length() > 524_288L)) {
            fetch(
                url = AsrCatalog.VAD_URL,
                key = SHARED_VAD,
                label = "voice activity detector",
                expectedBytes = AsrCatalog.VAD_BYTES
            ) { input, _ -> gunzipTo(input, vad, SHARED_VAD, "voice activity detector", 0L) }
        }
        val para = paraFile(context)
        if (!(para.isFile && para.length() > 262_144L)) {
            try {
                fetch(
                    url = AsrCatalog.PARA_URL,
                    key = SHARED_PAR,
                    label = "paragraph model",
                    expectedBytes = AsrCatalog.PARA_BYTES
                ) { input, _ -> gunzipTo(input, para, SHARED_PAR, "paragraph model", 0L) }
            } catch (_: Throwable) {
                // Paragraphing is cosmetic: recognition works without it.
                clear(SHARED_PAR)
            }
        }
    }

    /**
     * Streams [url] and hands the gzip stream to [consume] together with the
     * expected compressed size (0 when the server does not say).
     */
    private fun fetch(
        url: String,
        key: String,
        label: String,
        expectedBytes: Long,
        consume: (java.io.InputStream, Long) -> Unit
    ) {
        update(AsrDownload(key, label, 0f, 0L, expectedBytes))
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} for $url")
            }
            val body = response.body ?: throw IllegalStateException("empty response from $url")
            val total = body.contentLength().takeIf { it > 0 } ?: expectedBytes
            CountingInputStream(body.byteStream()) { read ->
                update(
                    AsrDownload(
                        key = key,
                        label = label,
                        progress = if (total > 0) (read.toFloat() / total).coerceIn(0f, 0.95f) else 0f,
                        bytes = read,
                        totalBytes = total
                    )
                )
            }.use { stream -> consume(stream, total) }
            update(AsrDownload(key, label, 1f, total, total, done = true))
        }
    }

    private fun gunzipTo(
        compressed: java.io.InputStream,
        target: File,
        key: String,
        label: String,
        expectedBytes: Long
    ) {
        val temp = File(target.parentFile, "${target.name}.part")
        if (temp.exists()) temp.delete()
        try {
            GZIPInputStream(compressed, 1 shl 16).use { gz ->
                FileOutputStream(temp).use { out ->
                    val buffer = ByteArray(1 shl 20)
                    var written = 0L
                    while (true) {
                        val read = gz.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        written += read
                        if (expectedBytes > 0) {
                            update(
                                AsrDownload(
                                    key = key,
                                    label = label,
                                    progress = 0.99f,
                                    bytes = written,
                                    totalBytes = expectedBytes
                                )
                            )
                        }
                    }
                    out.flush()
                }
            }
            if (temp.length() < 524_288L) {
                throw IllegalStateException("decompressed model is too small")
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                throw IllegalStateException("could not move the model into place")
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun requireSpace(context: Context, compressedBytes: Long) {
        val stat = StatFs(dir(context).absolutePath)
        val available = stat.availableBytes
        val needed = compressedBytes * 4 + 64L * 1024 * 1024
        if (available < needed) {
            throw IllegalStateException(
                "not enough free space: need about ${AsrCatalog.megabytes(needed)}, " +
                    "have ${AsrCatalog.megabytes(available)}"
            )
        }
    }

    private class CountingInputStream(
        private val delegate: java.io.InputStream,
        private val onRead: (Long) -> Unit
    ) : java.io.InputStream() {
        private var read = 0L

        override fun read(): Int {
            val value = delegate.read()
            if (value >= 0) {
                read++
                onRead(read)
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                read += count
                onRead(read)
            }
            return count
        }

        override fun close() = delegate.close()
    }
}
