package com.example.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * The voices that are already installed on the phone (Google TTS, Samsung TTS, …).
 *
 * They cost no download and work on every ABI — including the 32-bit phones that cannot
 * carry the 400 MB of neural models — so they are offered next to the built-in cast
 * instead of replacing it. Everything here is opt-in by simply picking a "📱" voice.
 */
object SystemTts {
    private const val TAG = "BalaSpeakSystemTts"
    private const val MAX_VOICES = 60

    private var engine: TextToSpeech? = null
    private var initResult: CompletableDeferred<Boolean>? = null
    private var started = false
    private val counter = AtomicInteger(0)

    private val _voices = MutableStateFlow<List<FriendlyVoice>>(emptyList())
    /** Every installed voice of the device's TTS engine, ready for the picker. */
    val voicesFlow: StateFlow<List<FriendlyVoice>> = _voices.asStateFlow()

    fun get(context: Context): SystemTts {
        ensureStarted(context)
        return this
    }

    @Synchronized
    fun ensureStarted(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val deferred = CompletableDeferred<Boolean>()
        initResult = deferred
        try {
            engine = TextToSpeech(app) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    publish()
                    if (!deferred.isCompleted) deferred.complete(true)
                } else {
                    if (!deferred.isCompleted) deferred.complete(false)
                    Log.i(TAG, "device TTS engine unavailable (status $status)")
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "device TTS init failed: ${t.message}")
            if (!deferred.isCompleted) deferred.complete(false)
        }
    }

    private fun publish() {
        val tts = engine ?: return
        val installed = try {
            tts.voices.orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }
        val usable = installed
            .filter { voice ->
                val offline = !voice.isNetworkConnectionRequired
                val notMissing =
                    voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
                offline && notMissing
            }
            .sortedBy { it.locale.displayName }
            .take(MAX_VOICES)
        _voices.value = usable.map { voice -> toFriendly(voice) }
        Log.i(TAG, "device voices available: ${_voices.value.size}")
    }

    private fun toFriendly(voice: Voice): FriendlyVoice {
        val locale: java.util.Locale = voice.locale
        val label = locale.displayName.ifBlank { locale.language }
        return FriendlyVoice(
            id = "sys:${voice.name}",
            displayName = "📱 $label · ${shortName(voice)}",
            languageGroup = label,
            locale = locale,
            sampleText = sampleFor(locale),
            isSystemVoice = true,
            systemVoice = voice,
            rolePitch = 1f,
            roleRate = 1f,
            ready = true
        )
    }

    private fun shortName(voice: Voice): String {
        val raw = voice.name
        return raw.substringAfter("x-", raw).replace('-', ' ').ifBlank { raw }
    }

    private fun sampleFor(locale: java.util.Locale): String = when (locale.language.lowercase()) {
        "bn" -> "আসসালামু আলাইকুম, এটি আমার ফোনের কণ্ঠ।"
        "hi" -> "नमस्ते, यह मेरी फ़ोन की आवाज़ है।"
        "ur" -> "السلام علیکم، یہ میرے فون کی آواز ہے۔"
        "ar" -> "مرحبا، هذا صوت هاتفي."
        else -> "Hello, this is the voice that is already installed on my phone."
    }

    fun isSystemVoiceId(voiceId: String?): Boolean =
        voiceId != null && voiceId.startsWith("sys:")

    private suspend fun awaitEngine(): TextToSpeech? {
        val deferred = initResult ?: return engine
        if (!deferred.isCompleted) withTimeoutOrNull(6000) { deferred.await() }
        return engine
    }

    private fun applyVoice(tts: TextToSpeech, voiceId: String?) {
        val wanted = voiceId?.removePrefix("sys:") ?: return
        try {
            tts.voices?.firstOrNull { it.name == wanted }?.let { tts.voice = it }
        } catch (t: Throwable) {
            Log.w(TAG, "cannot select $wanted: ${t.message}")
        }
    }

    /** Speaks immediately (preview button). */
    fun speak(context: Context, voiceId: String?, text: String, speed: Float, pitch: Float): Boolean {
        ensureStarted(context)
        val tts = engine ?: return false
        applyVoice(tts, voiceId)
        return try {
            tts.setSpeechRate(speed.coerceIn(0.4f, 2.0f))
            tts.setPitch(pitch.coerceIn(0.5f, 2.0f))
            val id = "sys-preview-${counter.incrementAndGet()}"
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        } catch (t: Throwable) {
            Log.w(TAG, "speak failed: ${t.message}")
            false
        }
    }

    fun stop() {
        try {
            engine?.stop()
        } catch (_: Throwable) {
        }
    }

    /**
     * Renders [text] with the device voice into a 16-bit PCM WAV, the same shape the
     * neural engine produces, so the dubbing pipeline can mix it unchanged.
     */
    suspend fun synthesizeToWav(
        context: Context,
        text: String,
        voiceId: String?,
        speed: Float,
        pitch: Float,
        outFile: File
    ): Boolean {
        ensureStarted(context)
        val tts = try {
            awaitEngine()
        } catch (t: Throwable) {
            null
        } ?: return false
        applyVoice(tts, voiceId)
        val utteranceId = "sys-synth-${counter.incrementAndGet()}"
        outFile.parentFile?.mkdirs()
        outFile.delete()
        return try {
            tts.setSpeechRate(speed.coerceIn(0.4f, 2.0f))
            tts.setPitch(pitch.coerceIn(0.5f, 2.0f))
            val ok = suspendCancellableCoroutine<Boolean> { cont ->
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) {
                        if (id == utteranceId && cont.isActive) cont.resume(true)
                    }

                    override fun onError(id: String?) {
                        if (cont.isActive) cont.resume(false)
                    }

                    override fun onError(id: String?, errorCode: Int) {
                        if (cont.isActive) cont.resume(false)
                    }
                })
                val queued = tts.synthesizeToFile(text, null, outFile, utteranceId)
                if (queued != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
            }
            ok && outFile.exists() && outFile.length() > 44
        } catch (t: Throwable) {
            Log.w(TAG, "synthesizeToWav failed: ${t.message}")
            com.example.util.CrashLog.append(
                context, "sysTts: ${t.javaClass.simpleName}: ${t.message}"
            )
            false
        }
    }
}
