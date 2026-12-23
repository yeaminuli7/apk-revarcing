package com.example.tts.neural

import android.content.Context
import android.util.Log
import org.json.JSONObject

/**
 * ╔══════════════════════════════════════════════════════════════════════════════╗
 * ║  👉 এই ফাইলেই আপনার লিংক বসাবেন  /  PUT YOUR OWN LINKS HERE                  ║
 * ╠══════════════════════════════════════════════════════════════════════════════╣
 * ║                                                                              ║
 * ║  নিচের `defaults`-এ তিনটা প্যাক আছে (১ বাংলা, ২ হিন্দি, ৩ ইংরেজি)।             ║
 * ║  প্রতিটার `zipUrl` লাইনটা শুধু বদলে দিন — যেমন:                                ║
 * ║                                                                              ║
 * ║    zipUrl = "https://github.com/আপনার-নাম/balaspeak-voices/releases/          ║
 * ║                download/v1/VoicePack-1-Bengali.zip",                         ║
 * ║                                                                              ║
 * ║  আর কিছু করতে হবে না: অ্যাপ নিজেই ওই লিংক থেকে ডাউনলোড করবে, জিপটা খুলবে     ║
 * ║  আর কণ্ঠগুলো ইনস্টল করে নেবে (অন্য সফটওয়্যার যেমন নিজের সার্ভার থেকে নামায়)।  ║
 * ║                                                                              ║
 * ║  লিংক বদলানোর দ্বিতীয় উপায় — রিবিল্ড ছাড়াই:                                 ║
 * ║    app/src/main/assets/tts/model-sources.json  →  "packs": [ … ]             ║
 * ║    অথবা অ্যাপের ভেতরেই: Settings → 🎙️ AI Voice Packs → 🌐 লিংক                ║
 * ║                                                                              ║
 * ║  তৃতীয় উপায় — লিংক ছাড়াই: ওই একই স্ক্রিনে "📁 ফোন থেকে জিপ" চেপে ডাউনলোড    ║
 * ║  করা VoicePack-*.zip ফাইলটা সরাসরি বেছে নিন।                                  ║
 * ║                                                                              ║
 * ╚══════════════════════════════════════════════════════════════════════════════╝
 *
 *  Zip layout the app expects (it is exactly what scripts/build_voice_packs.py makes):
 *
 *      pack.json                    ← optional but nice: {"lang":"bn", …}
 *      README.txt                   ← ignored
 *      tts/bn/model.onnx            ← installed to files/tts/bn/model.onnx
 *      tts/bn/tokens.txt
 *      tts/bn/vocos.int8.onnx
 *
 *  The `lang` in pack.json (or the `tts/<lang>/` prefix) decides the destination folder.
 */
object VoicePackCatalog {

    /** Where the packs live today. Change these three lines and you are done. */
    private const val RELEASE = "https://github.com/yeaminuli7/apk-revarcing/releases/download/voice-packs-v1"

    data class Pack(
        val id: Int,
        val lang: String,
        val title: String,
        val engine: String,
        val zipUrl: String,
        val bytes: Long,
        val femaleNames: List<String>,
        val maleNames: List<String>,
        val roles: Int,
        val licence: String
    ) {
        val speakers: Int get() = femaleNames.size + maleNames.size
        val female: Int get() = femaleNames.size
        val male: Int get() = maleNames.size
        val sizeMb: Long get() = (bytes + 1_048_575L) / 1_048_576L
        val fileName: String get() = zipUrl.substringAfterLast('/').ifBlank { "VoicePack-$id.zip" }
    }

    val defaults: List<Pack> = listOf(
        Pack(
            id = 1,
            lang = "bn",
            title = "ভয়েস প্যাক ১ — বাংলা",
            engine = "Matcha (Indic-Tiny / Rasa) + Vocos vocoder",
            zipUrl = "$RELEASE/VoicePack-1-Bengali.zip",
            bytes = 43_976_825L,
            femaleNames = listOf("সিদ্ধি (sid 0)"),
            maleNames = listOf("অর্ণব (sid 1)"),
            roles = 18,
            licence = "CC-BY-4.0 (Indic-Tiny / Rasa) · vocoder MIT"
        ),
        Pack(
            id = 2,
            lang = "hi",
            title = "ভয়েস প্যাক ২ — हिन्दी",
            engine = "Piper / VITS",
            zipUrl = "$RELEASE/VoicePack-2-Hindi.zip",
            bytes = 67_329_634L,
            femaleNames = listOf("priyamvada"),
            maleNames = listOf("pratham", "rohan"),
            roles = 18,
            licence = "Piper voice licences"
        ),
        Pack(
            id = 3,
            lang = "en",
            title = "ভয়েস প্যাক ৩ — English",
            engine = "Kokoro v1.0 int8",
            zipUrl = "$RELEASE/VoicePack-3-English.zip",
            bytes = 132_963_530L,
            femaleNames = listOf(
                "af_heart", "af_bella", "af_nicole", "af_nova", "af_sarah", "af_sky",
                "bf_alice", "bf_emma", "bf_isabella", "bf_lily"
            ),
            maleNames = listOf(
                "am_michael", "am_fenrir", "am_onyx", "am_puck", "am_echo",
                "bm_daniel", "bm_george", "bm_lewis"
            ),
            roles = 31,
            licence = "Apache-2.0"
        )
    )

    private const val TAG = "VoicePackCatalog"
    private const val ASSET = "tts/model-sources.json"

    /**
     * The packs the app offers in "add a voice pack": the Kotlin defaults, with any
     * `packs` array in `assets/tts/model-sources.json` (or the user's saved JSON)
     * overriding the URL / size / names. That keeps "change the link" possible without
     * touching Kotlin at all.
     */
    fun packs(context: Context): List<Pack> {
        val override = runCatching { readOverride(context) }.getOrNull() ?: return defaults
        if (override.isEmpty()) return defaults
        val merged = defaults.map { base ->
            override[base.id]?.let { o ->
                base.copy(
                    zipUrl = o.optString("zip", o.optString("url", base.zipUrl)),
                    bytes = if (o.has("bytes")) o.optLong("bytes") else base.bytes,
                    title = o.optString("name", base.title),
                    lang = o.optString("lang", base.lang)
                )
            } ?: base
        }.toMutableList()
        for ((_, o) in override) {
            val id = o.optInt("id", 0)
            if (id == 0 || merged.any { it.id == id }) continue
            val names = o.optJSONArray("female_names")
            val males = o.optJSONArray("male_names")
            merged.add(
                Pack(
                    id = id,
                    lang = o.optString("lang", "en"),
                    title = o.optString("name", "ভয়েস প্যাক $id"),
                    engine = o.optString("engine", "custom"),
                    zipUrl = o.optString("zip", o.optString("url", "")),
                    bytes = o.optLong("bytes", 0L),
                    femaleNames = names?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }
                        ?: emptyList(),
                    maleNames = males?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }
                        ?: emptyList(),
                    roles = o.optInt("roles", 18),
                    licence = o.optString("licence", "custom pack")
                )
            )
        }
        return merged
    }

    private fun readOverride(context: Context): Map<Int, JSONObject>? {
        val prefs = context.getSharedPreferences("model_sources", Context.MODE_PRIVATE)
        val raw = prefs.getString("sources_json", null) ?: runCatching {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return null
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("packs") ?: return null
        val map = LinkedHashMap<Int, JSONObject>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            map[item.optInt("id", i + 1)] = item
        }
        Log.i(TAG, "catalog override: ${map.size} pack(s)")
        return map
    }
}
