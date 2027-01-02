package com.example.asr

/**
 * One downloadable model pack. tinyasr ships one INT4 Zipformer pack per
 * language or language family (29-38 MB), so a pack can cover several languages.
 */
data class AsrPack(
    val name: String,
    val languages: List<String>,
    val compressedBytes: Long
)

/** A language the user can transcribe offline, and the pack that contains it. */
data class AsrLanguage(
    val code: String,
    val label: String,
    val pack: String
)

/** Which engine the Transcribe screen uses. */
object AsrEngineMode {
    const val ONLINE = "online"
    const val OFFLINE = "offline"
}

/**
 * Offline speech models — dkaraush/tinyasr (Telegram), Apache-2.0, quantized INT4
 * Zipformer RNN-T with a Silero VAD front end. Everything is fetched from the
 * upstream repository at a pinned commit so the model format always matches the
 * engine that is compiled into the APK.
 */
object AsrCatalog {

    /** Engine and models are pinned together: model files are version-checked. */
    const val TINYASR_COMMIT = "82df8aaa266baacd80f54f80459028dd24e55b31"

    private const val RAW =
        "https://raw.githubusercontent.com/dkaraush/tinyasr/$TINYASR_COMMIT/models"

    const val VAD_FILE_NAME = "silero_vad.onnx"
    const val VAD_URL = "$RAW/silero_vad.onnx.gz"
    const val VAD_BYTES = 1_936_861L

    /** Optional paragraph splitter: turns long transcripts into real paragraphs. */
    const val PARA_FILE_NAME = "tinypar.tpar"
    const val PARA_URL = "$RAW/tinypar.tpar.gz"
    const val PARA_BYTES = 714_848L

    val packs: List<AsrPack> = listOf(
        AsrPack("bn", listOf("bn"), 35_834_382L),
        AsrPack("en-es-it-pt", listOf("en", "es", "it", "pt"), 32_201_841L),
        AsrPack("hi-mr-ur", listOf("hi", "ur"), 31_845_599L),
        AsrPack("ar", listOf("ar"), 31_288_207L),
        AsrPack("fr-de", listOf("fr", "de"), 32_274_593L),
        AsrPack("id-ms", listOf("id"), 31_307_751L),
        AsrPack("en-ru-uk", listOf("ru"), 33_400_935L),
        AsrPack("ja", listOf("ja"), 38_764_152L),
        AsrPack("ko", listOf("ko"), 37_771_646L),
        AsrPack("zh", listOf("zh"), 37_248_441L),
        AsrPack("tr-az", listOf("tr"), 31_313_514L),
        AsrPack("vi", listOf("vi"), 36_794_081L),
        AsrPack("th-lo", listOf("th"), 36_804_890L),
        AsrPack("en-fa", listOf("fa"), 30_111_631L),
        AsrPack("my", listOf("my"), 35_838_550L),
        AsrPack("ta-te-kn-ml", listOf("ta", "te"), 38_749_394L)
    )

    /**
     * The languages offered in the UI, in the order they are shown. English rides
     * along with es/it/pt (one download covers four languages).
     */
    val languages: List<AsrLanguage> = listOf(
        AsrLanguage("bn", "বাংলা (Bengali)", "bn"),
        AsrLanguage("en", "English", "en-es-it-pt"),
        AsrLanguage("hi", "हिन्दी (Hindi)", "hi-mr-ur"),
        AsrLanguage("ur", "اردو (Urdu)", "hi-mr-ur"),
        AsrLanguage("ar", "العربية (Arabic)", "ar"),
        AsrLanguage("es", "Español (Spanish)", "en-es-it-pt"),
        AsrLanguage("it", "Italiano (Italian)", "en-es-it-pt"),
        AsrLanguage("pt", "Português (Portuguese)", "en-es-it-pt"),
        AsrLanguage("fr", "Français (French)", "fr-de"),
        AsrLanguage("de", "Deutsch (German)", "fr-de"),
        AsrLanguage("id", "Bahasa Indonesia", "id-ms"),
        AsrLanguage("ru", "Русский (Russian)", "en-ru-uk"),
        AsrLanguage("ja", "日本語 (Japanese)", "ja"),
        AsrLanguage("ko", "한국어 (Korean)", "ko"),
        AsrLanguage("zh", "中文 (Chinese)", "zh"),
        AsrLanguage("tr", "Türkçe (Turkish)", "tr-az"),
        AsrLanguage("vi", "Tiếng Việt (Vietnamese)", "vi"),
        AsrLanguage("th", "ไทย (Thai)", "th-lo"),
        AsrLanguage("fa", "فارسی (Persian)", "en-fa"),
        AsrLanguage("my", "မြန်မာ (Burmese)", "my"),
        AsrLanguage("ta", "தமிழ் (Tamil)", "ta-te-kn-ml"),
        AsrLanguage("te", "తెలుగు (Telugu)", "ta-te-kn-ml")
    )

    fun pack(name: String): AsrPack = packs.first { it.name == name }

    fun languageFor(code: String): AsrLanguage? = languages.firstOrNull { it.code == code }

    fun packForLanguage(code: String): AsrPack? =
        languageFor(code)?.let { language -> packs.firstOrNull { it.name == language.pack } }

    fun urlFor(pack: AsrPack): String = "$RAW/${pack.name}.tzf.gz"

    fun megabytes(bytes: Long): String = String.format("%.0f MB", bytes / 1_048_576.0)

    /**
     * What a pack occupies once un-gzipped. The INT4 weights barely compress, so
     * the model on disk is about the download size plus a few MB for VAD/tinypar.
     */
    fun onDiskBytes(compressedBytes: Long): Long = compressedBytes + 4L * 1024 * 1024
}
