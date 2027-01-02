package com.example.translate

/**
 * The downloadable tinytranslate packs (dkaraush/tinytranslate, Apache-2.0).
 *
 * A language pair needs five files: the shared [CORE] once, then the vocabulary
 * and embeddings of both languages plus the encoder of the source and the decoder
 * of the target. Numbers are the upstream .ttpack.gz sizes; they are only used to
 * show the user roughly how much a download costs.
 */
data class TranslatePack(
    /** "core", "bn", "bn_in" or "bn_out". */
    val key: String,
    val fileName: String,
    val approxBytes: Long,
    val label: String
)

object TinyTranslateCatalog {

    /** Pinned upstream commit: models and code are always the same revision. */
    const val REF = "7a5531ca12c0712394664dd7dc9f94d888c9a6c5"

    private const val BASE =
        "https://raw.githubusercontent.com/dkaraush/tinytranslate/$REF/models"

    const val CORE_BYTES = 25_417_297L
    private const val LANG_BYTES = 3_390_000L
    private const val ENCODER_BYTES = 7_020_000L
    private const val DECODER_BYTES = 7_430_000L

    /** Packs the upstream model ships (82 languages). */
    val languages: Set<String> = setOf(
        "af", "am", "ar", "as", "az", "ba", "be", "bg", "bn", "bs", "ca", "cs", "cy", "da",
        "de", "el", "en", "es", "et", "fa", "fi", "fr", "gl", "gu", "he", "hi", "hr", "hu",
        "hy", "id", "is", "it", "ja", "jv", "ka", "kk", "km", "kn", "ko", "ku", "ky", "lo",
        "lt", "lv", "mk", "ml", "mn", "mr", "ms", "mt", "my", "ne", "nl", "no", "or", "pa",
        "pl", "ps", "pt", "ro", "ru", "si", "sk", "sl", "so", "sq", "sr", "sv", "ta", "te",
        "tg", "th", "tk", "tl", "tr", "tt", "uk", "ur", "uz", "vi", "yue", "zh"
    )

    val core = TranslatePack("core", "core.ttpack.gz", CORE_BYTES, "shared core")

    fun supports(code: String): Boolean = normalize(code) in languages

    /** The app uses "zh-cn"/"zh-CN" in places; the packs are plain "zh". */
    fun normalize(code: String): String {
        val lower = code.trim().lowercase()
        return when {
            lower.startsWith("zh") -> "zh"
            lower.isEmpty() -> lower
            else -> lower.substringBefore('-').substringBefore('_')
        }
    }

    /**
     * Everything that has to be on disk before [src] can be translated into [tgt],
     * in download order. Empty when a language is not covered by the packs.
     */
    fun packsFor(src: String, tgt: String): List<TranslatePack> {
        val source = normalize(src)
        val target = normalize(tgt)
        if (source !in languages || target !in languages) return emptyList()

        val result = mutableListOf(core)
        // The vocabulary/embedding pack of a language is shared by both directions.
        fun addLanguage(lang: String) {
            result += TranslatePack(lang, "$lang.ttpack.gz", LANG_BYTES, "$lang vocabulary")
        }

        addLanguage(source)
        result += TranslatePack("${source}_in", "${source}_in.ttpack.gz", ENCODER_BYTES, "$source encoder")
        if (target != source) addLanguage(target)
        result += TranslatePack("${target}_out", "${target}_out.ttpack.gz", DECODER_BYTES, "$target decoder")
        return result.distinctBy { it.key }
    }

    /** Compressed size of what a pair still needs (0 when unsupported). */
    fun approxBytesFor(src: String, tgt: String): Long =
        packsFor(src, tgt).sumOf { it.approxBytes }

    fun url(pack: TranslatePack): String = "$BASE/${pack.fileName}"

    fun megabytes(bytes: Long): String =
        if (bytes >= 1_000_000L) String.format("%.0f MB", bytes / 1_000_000.0)
        else String.format("%.1f MB", bytes / 1_000_000.0)
}
