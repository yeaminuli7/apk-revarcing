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
 * The phone's own TTS engine (Google Speech Services, Samsung TTS, …) — the ONLY
 * voice source in this app. Nothing is downloaded: every installed voice shows up
 * in the picker, offline and network-backed alike, and renders previews as well
 * as the dubbing pipeline's WAV segments.
 */
object SystemTts {
    private const val TAG = "BalaSpeakSystemTts"
    private const val MAX_VOICES = 60

    private var engine: TextToSpeech? = null
    private var initResult: CompletableDeferred<Boolean>? = null
    private var started = false
    private val counter = AtomicInteger(0)

    /**
     * Consecutive synthesises that produced no audio at all. A device engine that
     * stops answering (no onDone, no onError — common with network voices when the
     * phone is offline) would otherwise hang the dubbing queue forever.
     */
    private val failureStreak = AtomicInteger(0)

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
        // Every voice the engine actually has — offline ones first (they always
        // work), network-backed Google voices included: they are part of the
        // phone's own speech services, not something this app downloads.
        val usable = installed
            .filter { voice ->
                voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
            }
            .sortedWith(
                compareBy<Voice> { it.isNetworkConnectionRequired }
                    .thenBy { it.locale.displayName }
            )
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
            // Previews say the same thing in every language: "This is my voice for BalaSpeak".
            sampleText = VoiceSamples.line(locale.language),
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

    /** How long a single line may take before we assume the engine went silent. */
    private fun budgetFor(text: String): Long =
        (12_000L + text.length * 120L).coerceIn(20_000L, 90_000L)

    fun failureStreak(): Int = failureStreak.get()

    fun resetFailureStreak() {
        failureStreak.set(0)
    }

    /** Throws the engine away and boots a fresh one — recovers a wedged engine. */
    @Synchronized
    fun restart(context: Context) {
        Log.w(TAG, "restarting the device TTS engine after repeated silence")
        try { engine?.stop() } catch (_: Throwable) {
        }
        try { engine?.shutdown() } catch (_: Throwable) {
        }
        engine = null
        initResult = null
        started = false
        failureStreak.set(0)
        _voices.value = emptyList()
        ensureStarted(context)
    }

    /** Restart only when the engine has missed several lines in a row. */
    fun restartIfWedged(context: Context) {
        if (failureStreak.get() >= 3) restart(context)
    }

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

    /**
     * Speaks immediately (preview button).
     * [langCode] is used when no voice id matched — set the engine's language so
     * the text still goes out in the right tongue.
     */
    fun speak(context: Context, voiceId: String?, text: String, speed: Float, pitch: Float, langCode: String? = null): Boolean {
        ensureStarted(context)
        val tts = engine ?: return false
        applyVoice(tts, voiceId)
        if (voiceId == null && langCode != null) {
            try { tts.setLanguage(VoiceCast.localeFor(langCode)) } catch (t: Throwable) { /* engine default */ }
        }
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
     * Renders [text] with the device voice into a 16-bit PCM WAV — the shape the
     * dubbing pipeline expects, so segments mix unchanged.
     */
    suspend fun synthesizeToWav(
        context: Context,
        text: String,
        voiceId: String?,
        speed: Float,
        pitch: Float,
        outFile: File,
        langCode: String? = null
    ): Boolean {
        ensureStarted(context)
        val tts = try {
            awaitEngine()
        } catch (t: Throwable) {
            null
        } ?: run {
            failureStreak.incrementAndGet()
            return false
        }
        val utteranceId = "sys-synth-${counter.incrementAndGet()}"
        outFile.parentFile?.mkdirs()
        outFile.delete()

        // Hard per-line deadline: an engine that never answers must not freeze the
        // dubbing queue (this is what made long jobs stop at e.g. 220/250 cards).
        val rendered = withTimeoutOrNull(budgetFor(text)) {
            try {
                applyVoice(tts, voiceId)
                if (voiceId == null && langCode != null) {
                    try { tts.setLanguage(VoiceCast.localeFor(langCode)) } catch (t: Throwable) { /* engine default */ }
                }
                tts.setSpeechRate(speed.coerceIn(0.4f, 2.0f))
                tts.setPitch(pitch.coerceIn(0.5f, 2.0f))
                suspendCancellableCoroutine<Boolean> { cont ->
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
                    // Timed out or cancelled: drop whatever the engine still queued.
                    cont.invokeOnCancellation {
                        try { tts.stop() } catch (_: Throwable) {
                        }
                    }
                    val queued = tts.synthesizeToFile(text, null, outFile, utteranceId)
                    if (queued != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "synthesizeToWav failed: ${t.message}")
                false
            }
        }

        val ok = rendered == true && outFile.exists() && outFile.length() > 44
        if (ok) {
            failureStreak.set(0)
        } else {
            failureStreak.incrementAndGet()
            try { tts.stop() } catch (_: Throwable) {
            }
            outFile.delete()
        }
        return ok
    }
}
