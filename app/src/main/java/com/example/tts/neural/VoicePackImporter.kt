package com.example.tts.neural

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/**
 * Installs a voice pack from a ZIP — no bzip2, no tar, just unzip.
 *
 * Three entry points, all ending in the same place (`filesDir/tts/<lang>/…`):
 *   * [importFromUri]  — the user picked a ZIP from Downloads / Drive / SD card,
 *   * [importFromUrl]  — the user pasted a link (or tapped a catalogue pack),
 *   * [importZipFile]  — a ZIP that is already on disk (after the download above).
 *
 * The ZIP may be flat (`tts/bn/model.onnx`) or straight inside a folder
 * (`VoicePack-1-Bengali/tts/bn/model.onnx`); `pack.json` decides the language when it is
 * present, otherwise the `tts/<lang>/` path does.
 */
object VoicePackImporter {

    private const val TAG = "VoicePackImporter"

    data class Imported(val lang: String, val files: Int, val bytes: Long, val from: String)

    class ImportException(message: String) : Exception(message)

    private val client by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.MINUTES)
            .build()
    }

    // ------------------------------------------------------------------ sources

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        onProgress: (Long) -> Unit = {}
    ): Imported = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "pack-pick-${System.currentTimeMillis()}.zip")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { out -> input.copyTo(out) }
                onProgress(temp.length())
            } ?: throw ImportException("ফাইলটা খোলা যাচ্ছে না (অনুমতি?)")
            extract(context, temp, "ফোন থেকে বাছা ফাইল")
        } finally {
            temp.delete()
        }
    }

    suspend fun importFromUrl(
        context: Context,
        url: String,
        expectedBytes: Long = 0L,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Imported = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!clean.startsWith("http")) throw ImportException("লিংক https:// দিয়ে শুরু হতে হবে")
        val temp = File(context.cacheDir, "pack-dl-${System.currentTimeMillis()}.zip")
        try {
            val request = Request.Builder().url(clean).header("User-Agent", "BalaSpeak/3.8").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw ImportException("ডাউনলোড হলো না (HTTP ${response.code})")
                val body = response.body ?: throw ImportException("সার্ভার খালি উত্তর দিয়েছে")
                val total = body.contentLength().takeIf { it > 0 } ?: expectedBytes
                var received = 0L
                body.byteStream().use { input ->
                    temp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            received += n
                            onProgress(received, total)
                        }
                    }
                }
                if (received < 1024) throw ImportException("নামানো ফাইলটা খালি ($received bytes)")
                if (total > 0 && received < total * 90L / 100L) {
                    throw ImportException("ডাউনলোড অসম্পূর্ণ ($received / $total)")
                }
            }
            extract(context, temp, pathOf(clean))
        } finally {
            temp.delete()
        }
    }

    suspend fun importZipFile(context: Context, zip: File, from: String = "স্থানীয় ফাইল"): Imported =
        withContext(Dispatchers.IO) { extract(context, zip, from) }

    // ------------------------------------------------------------------ zip

    /** Only for showing "which pack is this?" in the UI. */
    fun peek(context: Context, zip: File): JSONObject? = runCatching {
        ZipFile(zip).use { zf ->
            val entry = zf.getEntry("pack.json") ?: zf.entries().asSequence()
                .firstOrNull { it.name.endsWith("pack.json") }
            val text = entry?.let { e ->
                zf.getInputStream(e).bufferedReader().use { it.readText() }
            }
            text?.let { JSONObject(it) }
        }
    }.getOrNull()

    private fun extract(context: Context, zip: File, from: String): Imported {
        if (!zip.exists() || zip.length() < 1024) {
            throw ImportException("জিপ ফাইলটাই নেই বা খুব ছোট")
        }
        var lang = ""
        var fileCount = 0
        var written = 0L

        ZipFile(zip).use { zf ->
            val entries = zf.entries().toList()
            val packEntry = entries.firstOrNull { it.name.endsWith("pack.json") && !it.isDirectory }
            val info: JSONObject? = packEntry?.let { e ->
                runCatching {
                    JSONObject(zf.getInputStream(e).bufferedReader().use { it.readText() })
                }.getOrNull()
            }
            lang = languageOf(info, entries.map { it.name })
                ?: throw ImportException("এই জিপে ভাষা চেনা যাচ্ছে না — pack.json বা tts/<lang>/ দরকার")

            val dest = File(context.filesDir, "tts/$lang")
            dest.mkdirs()
            val destPath = dest.canonicalFile.path

            for (entry in entries) {
                if (entry.isDirectory) continue
                val rel = relativePath(entry.name, lang) ?: continue
                val out = File(dest, rel)
                if (!out.canonicalFile.path.startsWith(destPath)) {
                    Log.w(TAG, "skipping suspicious entry ${entry.name}")
                    continue
                }
                out.parentFile?.mkdirs()
                zf.getInputStream(entry).use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            written += n
                        }
                    }
                }
                fileCount++
            }
            Log.i(TAG, "imported $from → tts/$lang ($fileCount files, $written bytes)")
        }

        if (fileCount == 0) throw ImportException("জিপে কোনো মডেল ফাইল পাওয়া যায়নি")
        return Imported(lang, fileCount, written, from)
    }

    /** `tts/bn/model.onnx` → `model.onnx`; `VoicePack-1/tts/bn/x` → `x`; `README.txt` → null. */
    private fun relativePath(name: String, lang: String): String? {
        var path = name.replace('\\', '/').trimStart('/')
        if (path.isEmpty() || path.endsWith("/")) return null
        val base = path.substringAfterLast('/')
        if (path.count { it == '/' } == 0 && (base.equals("README.txt", true) || base == "pack.json")) {
            return null
        }
        val idx = path.indexOf("tts/")
        if (idx >= 0) path = path.substring(idx + 4)
        if (path.startsWith("$lang/")) path = path.removePrefix("$lang/")
        if (path.isEmpty() || path.contains("..")) return null
        if (path == "pack.json" || path.startsWith("README")) return null
        return path
    }

    private fun languageOf(info: JSONObject?, names: List<String>): String? {
        info?.optString("lang")?.takeIf { it.isNotBlank() }?.let { return normalise(it) }
        for (name in names) {
            val path = name.replace('\\', '/')
            val marker = path.indexOf("tts/")
            if (marker >= 0) {
                val rest = path.substring(marker + 4)
                val lang = rest.substringBefore('/')
                if (lang.length in 2..5) return normalise(lang)
            }
        }
        val hint = names.firstOrNull()?.lowercase() ?: return null
        return when {
            hint.contains("bengali") || hint.contains("-bn") -> "bn"
            hint.contains("hindi") || hint.contains("-hi") -> "hi"
            hint.contains("english") || hint.contains("-en") -> "en"
            else -> null
        }
    }

    private fun normalise(lang: String): String = lang.trim().lowercase().substringBefore('-')

    private fun pathOf(url: String): String = url.substringAfterLast('/').ifBlank { url }
}
