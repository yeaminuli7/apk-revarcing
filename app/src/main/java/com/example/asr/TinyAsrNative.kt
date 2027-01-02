package com.example.asr

/**
 * Raw JNI surface of the tinyasr engine (see app/src/main/cpp/tinyasr_jni.c).
 *
 * The native library is built per ABI by scripts/build-tinyasr-android.sh. When it
 * is not inside the APK (a build without the native step, or an ABI we did not
 * build) [available] is false and the offline engine simply stays hidden.
 */
object TinyAsrNative {

    val available: Boolean = try {
        System.loadLibrary("tinyasr_jni")
        true
    } catch (t: Throwable) {
        false
    }

    /** Model files this library can read (10 = the TZF7 / Silero VAD v6 era). */
    fun version(): Int = if (available) nativeVersion() else 0

    fun lastError(): String = if (available) nativeError() ?: "" else "engine missing"

    private external fun nativeVersion(): Int
    external fun nativeError(): String?

    /** Loads the recogniser (.tzf) and the Silero VAD (.onnx). 0 on failure. */
    external fun nativeLoad(asrPath: String, vadPath: String?): Long

    external fun nativeSetPara(handle: Long, paraPath: String): Boolean
    external fun nativeSetThreads(handle: Long, threads: Int)

    /** Comma separated language codes the loaded model knows. */
    external fun nativeLangs(handle: Long): String?

    external fun nativeFree(handle: Long)

    /** One recognition run for exactly one language. 0 on failure. */
    external fun nativeFileNew(handle: Long, lang: String, beam: Int): Long

    /** Feeds 16 kHz mono float samples; returns the JSON array of ready pieces. */
    external fun nativeFilePush(handle: Long, pcm: FloatArray, offset: Int, length: Int): String?

    external fun nativeFileFinish(handle: Long)
    external fun nativeFileNext(handle: Long): String?
    external fun nativeFileProgress(handle: Long): Float
    external fun nativeFilePosition(handle: Long): Float
    external fun nativeFileFree(handle: Long)
}
