package com.example.tts.neural

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Where the downloadable voice models come from.
 *
 * The APK ships a tiny JSON map (`assets/tts/model-sources.json`) from a destination path
 * (`tts/bn/model.onnx`) to a real URL. Nothing in the Kotlin code hard-codes a host any more,
 * so the same APK can be pointed at GitHub releases, at a gofile folder the owner mirrored,
 * or at a private server — see Settings → 🎙️ AI Voice Packs → "ডাউনলোড লিংক".
 *
 * Resolution order:
 *   1. a JSON string saved in SharedPreferences (the in-app editor),
 *   2. `assets/tts/model-sources.json` (the default: the models-v1 GitHub release),
 *   3. the URL that used to be hard-coded in [NeuralVoiceManager] (last resort).
 */
object ModelSources {

    private const val TAG = "ModelSources"
    private const val ASSET = "tts/model-sources.json"
    private const val PREFS = "model_sources"
    private const val KEY_JSON = "sources_json"

    /** Where the mirrored models live today (see docs/VOICE-CATALOG.md). */
    const val DEFAULT_BASE =
        "https://github.com/yeaminuli7/apk-revarcing/releases/download/models-v1/"

    data class Sources(
        val base: String,
        val files: Map<String, String>,
        val origin: String
    ) {
        /** URL for one file: an explicit entry wins, then `base` + file name, then the old URL. */
        fun urlFor(dest: String, fallback: String): String {
            files[dest]?.let { if (it.startsWith("http")) return it.trim() }
            val b = base.trim()
            if (b.startsWith("http")) {
                val name = fallback.substringAfterLast('/')
                return if (b.endsWith("/")) "$b$name" else "$b/$name"
            }
            return fallback
        }

        /** Short "github.com", "gofile.io", … for the UI so the user knows where bytes come from. */
        fun host(): String = (files.values.firstOrNull { it.startsWith("http") } ?: base)
            .removePrefix("https://").removePrefix("http://")
            .substringBefore('/')
            .ifBlank { "server" }
    }

    @Volatile
    private var cached: Sources? = null

    fun current(context: Context): Sources {
        cached?.let { return it }
        val app = context.applicationContext
        val saved = prefs(app).getString(KEY_JSON, null)
        val fromPrefs = saved?.let { parse(it, "your link file") }
        val fromAsset = readAsset(app)?.let { parse(it, "built-in list") }
        val result = fromPrefs
            ?: fromAsset
            ?: Sources(DEFAULT_BASE, emptyMap(), "built-in list")
        cached = result
        return result
    }

    fun urlFor(context: Context, dest: String, fallback: String): String =
        current(context).urlFor(dest, fallback)

    fun host(context: Context): String = current(context).host()

    /** Save the user's own link map. Returns null on success, or a human message on failure. */
    fun saveOverride(context: Context, json: String): String? {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return "JSON খালি"
        val parsed = parse(trimmed, "your link file") ?: return "JSON ঠিক নেই — { \"files\": { … } } দরকার"
        if (parsed.files.isEmpty() && !parsed.base.startsWith("http")) {
            return "কোনো লিংক পাওয়া যায়নি"
        }
        prefs(context.applicationContext).edit().putString(KEY_JSON, trimmed).apply()
        cached = parsed
        Log.i(TAG, "custom sources saved (${parsed.files.size} links, origin=${parsed.origin})")
        return null
    }

    fun clearOverride(context: Context) {
        prefs(context.applicationContext).edit().remove(KEY_JSON).apply()
        cached = null
    }

    fun overrideText(context: Context): String? =
        prefs(context.applicationContext).getString(KEY_JSON, null)

    /** The JSON the app would use right now, for the editor. */
    fun currentText(context: Context): String {
        overrideText(context)?.let { return it }
        return readAsset(context.applicationContext) ?: """{ "base": "$DEFAULT_BASE", "files": {} }"""
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readAsset(context: Context): String? = try {
        context.assets.open(ASSET).bufferedReader().use { it.readText() }
    } catch (e: Throwable) {
        Log.w(TAG, "no $ASSET (${e.javaClass.simpleName}) — using the fallback URLs")
        null
    }

    private fun parse(json: String, origin: String): Sources? = try {
        val obj = JSONObject(json)
        val base = if (obj.has("base")) obj.optString("base") else ""
        val map = LinkedHashMap<String, String>()
        obj.optJSONObject("files")?.let { files ->
            for (key in files.keys()) {
                val value = files.optString(key)
                if (value.startsWith("http")) map[key] = value
            }
        }
        if (base.isBlank() && map.isEmpty()) null else Sources(base, map, origin)
    } catch (e: Throwable) {
        Log.w(TAG, "bad model-sources JSON from $origin: ${e.javaClass.simpleName}: ${e.message}")
        null
    }
}
