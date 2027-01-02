package com.example.translate

/**
 * Raw JNI surface of the tinytranslate engine (app/src/main/cpp/tinytranslate_jni.c).
 *
 * The native library is built per ABI by scripts/build-tinytranslate-android.sh.
 * When it is not inside the APK (a build without the native step, or an ABI we did
 * not build) [available] is false and the card simply stops offering the engine.
 */
object TinyTranslateNative {

    val available: Boolean = try {
        System.loadLibrary("tinytranslate_jni")
        true
    } catch (t: Throwable) {
        false
    }

    /** Model format version this library reads (3 = TTPACK03). */
    fun version(): Int = if (available) nativeVersion() else 0

    fun lastError(): String = if (available) nativeError() ?: "" else "engine missing"

    private external fun nativeVersion(): Int
    external fun nativeError(): String?

    /** Loads core.ttpack once; every language pair shares it. 0 on failure. */
    external fun nativeCoreLoad(corePath: String): Long

    external fun nativeCoreFree(core: Long)

    /** Loads one directed pair: <src>, <src>_in, <tgt>, <tgt>_out. 0 on failure. */
    external fun nativeLoad(
        core: Long,
        srcLangPath: String,
        srcInPath: String,
        tgtLangPath: String,
        tgtOutPath: String,
        threads: Int
    ): Long

    external fun nativeFree(translator: Long)

    /** One line of text. [informal] keeps the wording conversational. */
    external fun nativeTranslate(translator: Long, text: String, beam: Int, informal: Boolean): String?
}
