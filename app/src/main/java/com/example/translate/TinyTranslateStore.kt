package com.example.translate

import android.content.Context
import android.os.StatFs
import android.util.Log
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

/** Progress of one pack download; [key] is a [TranslatePack.key]. */
data class TranslateDownload(
    val key: String,
    val label: String,
    val progress: Float = 0f,
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    val done: Boolean = false,
    val error: String? = null
)

/**
 * Stores the un-gzipped .ttpack files under files/tinytranslate and fetches them
 * straight from the pinned upstream commit. A failed download never leaves a
 * half-written pack behind, so "installed" always means usable.
 */
object TinyTranslateStore {

    private const val TAG = "TinyTranslateStore"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val _downloads = MutableStateFlow<Map<String, TranslateDownload>>(emptyMap())
    val downloads: StateFlow<Map<String, TranslateDownload>> = _downloads.asStateFlow()

    fun dir(context: Context): File = File(context.filesDir, "tinytranslate").apply { mkdirs() }

    fun fileFor(context: Context, key: String): File = File(dir(context), "$key.ttpack")

    fun isInstalled(context: Context, key: String): Boolean {
        val file = fileFor(context, key)
        // Even the smallest vocabulary pack is > 3 MB once un-gzipped.
        return file.isFile && file.length() > 1_000_000L
    }

    fun isPairInstalled(context: Context, src: String, tgt: String): Boolean =
        TinyTranslateCatalog.packsFor(src, tgt).all { isInstalled(context, it.key) }

    fun installedBytes(context: Context): Long =
        dir(context).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    fun deleteAll(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        _downloads.value = emptyMap()
    }

    private fun update(download: TranslateDownload) {
        _downloads.value = _downloads.value + (download.key to download)
    }

    /**
     * Downloads whichever packs of the pair are missing. Progress goes to
     * [downloads]; [onStatus] is meant for the card's status line.
     */
    suspend fun ensurePair(
        context: Context,
        src: String,
        tgt: String,
        onStatus: (String) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val packs = TinyTranslateCatalog.packsFor(src, tgt)
        if (packs.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("tinytranslate has no pack for this language pair")
            )
        }
        try {
            for (pack in packs) {
                if (isInstalled(context, pack.key)) continue
                requireSpace(context, pack.approxBytes)
                onStatus("Downloading ${pack.label} (${TinyTranslateCatalog.megabytes(pack.approxBytes)})")
                fetch(context, TinyTranslateCatalog.url(pack), pack)
            }
            onStatus("Offline packs ready. No internet needed.")
            Result.success(Unit)
        } catch (t: Throwable) {
            Log.w(TAG, "pack download failed: ${t.message}")
            Result.failure(t)
        }
    }

    private fun fetch(context: Context, url: String, pack: TranslatePack) {
        update(TranslateDownload(pack.key, pack.label, 0f, 0L, pack.approxBytes))
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code} for $url")
            val body = response.body ?: throw IllegalStateException("empty response from $url")
            val total = body.contentLength().takeIf { it > 0 } ?: pack.approxBytes
            CountingInputStream(body.byteStream()) { read ->
                update(
                    TranslateDownload(
                        key = pack.key,
                        label = pack.label,
                        progress = if (total > 0) (read.toFloat() / total).coerceIn(0f, 0.95f) else 0f,
                        bytes = read,
                        totalBytes = total
                    )
                )
            }.use { stream -> gunzipTo(stream, pack, fileFor(context, pack.key)) }
            update(TranslateDownload(pack.key, pack.label, 1f, total, total, done = true))
        }
    }

    private fun gunzipTo(compressed: java.io.InputStream, pack: TranslatePack, target: File) {
        val temp = File(target.parentFile, "${target.name}.part")
        if (temp.exists()) temp.delete()
        try {
            GZIPInputStream(compressed, 1 shl 16).use { gz ->
                FileOutputStream(temp).use { out ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        val read = gz.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                }
            }
            if (temp.length() < 1_000_000L) throw IllegalStateException("unpacked ${pack.key} is too small")
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) throw IllegalStateException("could not move ${pack.key} into place")
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun requireSpace(context: Context, bytes: Long) {
        val stat = StatFs(dir(context).absolutePath)
        val needed = bytes + 64L * 1024 * 1024
        if (stat.availableBytes < needed) {
            throw IllegalStateException(
                "not enough free space: need about ${TinyTranslateCatalog.megabytes(needed)}, " +
                    "have ${TinyTranslateCatalog.megabytes(stat.availableBytes)}"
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
