package com.example.tts

import android.content.Context
import android.util.Log
import com.example.util.LanguageDetector
import com.example.util.SubtitleEntry
import com.example.tts.neural.PersonaSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class SentenceSpan(
    val text: String,
    val startCharOffset: Int,
    val endCharOffset: Int
)

enum class SpeechState {
    IDLE,
    INITIALIZING,
    READY,
    SPEAKING,
    PAUSED,
    ERROR
}

data class FriendlyVoice(
    val id: String,
    val displayName: String,
    val languageGroup: String,
    val locale: Locale,
    val sampleText: String = "",
    val isSystemVoice: Boolean = false,
    val systemVoice: android.speech.tts.Voice? = null,
    val rolePitch: Float = 1f,
    val roleRate: Float = 1f,
    /** Kept for API compatibility — always true: system voices are always ready. */
    val ready: Boolean = true
)

class TextToSpeechManager(private val context: Context) {

    /** Player for the current read-aloud sentence — stopped on pause/stop/skip. */
    private var sentencePlayer: android.media.MediaPlayer? = null

    private val _speechState = MutableStateFlow(SpeechState.INITIALIZING)
    val speechState: StateFlow<SpeechState> = _speechState.asStateFlow()

    private val _highlightRange = MutableStateFlow<Pair<Int, Int>?>(null)
    val highlightRange: StateFlow<Pair<Int, Int>?> = _highlightRange.asStateFlow()

    private val _currentSentenceIndex = MutableStateFlow(0)
    val currentSentenceIndex: StateFlow<Int> = _currentSentenceIndex.asStateFlow()

    private val _totalSentences = MutableStateFlow(0)
    val totalSentences: StateFlow<Int> = _totalSentences.asStateFlow()

    private val _selectedVoice = MutableStateFlow<String?>(null)
    val selectedVoice: StateFlow<String?> = _selectedVoice.asStateFlow()

    private val _speed = MutableStateFlow(1.0f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _pitch = MutableStateFlow(1.0f)
    val pitch: StateFlow<Float> = _pitch.asStateFlow()

    private val _autoFitSubtitleDuration = MutableStateFlow(true)
    val autoFitSubtitleDuration: StateFlow<Boolean> = _autoFitSubtitleDuration.asStateFlow()

    private val _previewingVoiceId = MutableStateFlow<String?>(null)
    val previewingVoiceId: StateFlow<String?> = _previewingVoiceId.asStateFlow()

    val concurrentListeners = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    var saveListener: CompletableDeferred<File?>? = null
    var saveFileTarget: File? = null

    private var fullText: String = ""
    private var sentences: List<SentenceSpan> = emptyList()
    private val coroutineScope = CoroutineScope(Dispatchers.Main)

    init {
        _speechState.value = SpeechState.READY
        // Start the phone's TTS engine right away so the installed voices are
        // enumerated before the picker opens.
        runCatching { SystemTts.ensureStarted(context) }
    }

    fun setSpeed(speed: Float) { _speed.value = speed }
    fun setPitch(pitch: Float) { _pitch.value = pitch }
    fun setAutoFitSubtitleDuration(enabled: Boolean) { _autoFitSubtitleDuration.value = enabled }
    fun setVoice(voiceName: String) { _selectedVoice.value = voiceName }

    fun getLocaleForLanguageCode(langCode: String): Locale {
        return when (langCode.lowercase()) {
            "bn" -> Locale("bn", "BD")
            "hi" -> Locale("hi", "IN")
            "ur" -> Locale("ur", "PK")
            "ar" -> Locale("ar", "SA")
            "ja" -> Locale.JAPAN
            "ko" -> Locale.KOREA
            "zh", "zh-cn" -> Locale.SIMPLIFIED_CHINESE
            "es" -> Locale("es", "ES")
            "fr" -> Locale.FRENCH
            "de" -> Locale.GERMAN
            "it" -> Locale.ITALY
            "pt" -> Locale("pt", "BR")
            "ru" -> Locale("ru", "RU")
            "id" -> Locale("id", "ID")
            "tr" -> Locale("tr", "TR")
            "th" -> Locale("th", "TH")
            "vi" -> Locale("vi", "VN")
            else -> Locale(langCode)
        }
    }

    fun applyVoiceOrLocale(voiceName: String?, fallbackLangCode: String? = null) {
        // Phone TTS engine only — voice selection happens per utterance in SystemTts.
    }

    /** Only the phone's own offline voices (Google Speech Services, Samsung TTS, …). */
    fun getFriendlyVoicesList(): List<FriendlyVoice> = SystemTts.voicesFlow.value

    /** Live voice list: exactly what the device's TTS engine has installed. */
    val voicesFlow: StateFlow<List<FriendlyVoice>> = SystemTts.voicesFlow

    /**
     * Best installed system voice for a language + gender.
     * Preference: same language → gender match → offline → country/quality score.
     * Returns null only when the device has no usable voice at all.
     */
    fun pickSystemVoiceId(lang: String?, gender: String?): String? {
        val pool = SystemTts.voicesFlow.value.filter { it.isSystemVoice }
        if (pool.isEmpty()) return null
        val langPool = lang?.let { l ->
            val code = l.lowercase(Locale.ROOT).substringBefore("-")
            pool.filter { it.locale.language.equals(code, ignoreCase = true) }
        }?.takeIf { it.isNotEmpty() } ?: pool
        val genderPool = gender?.let { g ->
            langPool.filter { VoiceCast.genderOfFriendly(it) == g }
        }?.takeIf { it.isNotEmpty() } ?: langPool
        return genderPool.maxByOrNull { scoreSystemVoice(it, lang) }?.id
    }

    private fun scoreSystemVoice(v: FriendlyVoice, lang: String?): Int {
        var value = (v.systemVoice?.quality ?: 0) * 10
        // Offline voices first — they always work, network ones only sometimes.
        // Offline voices synthesise reliably and fast; network voices can stall
        // forever on a bad connection, so they are only a last resort.
        if (v.systemVoice?.isNetworkConnectionRequired != true) value += 60
        if (lang != null) {
            val preferred = VoiceCast.preferredCountry(lang)
            val country = v.locale.country.uppercase(Locale.ROOT)
            if (preferred != null && country == preferred) value += 20
            if (lang.substringBefore("-") == "en" && country == "GB") value += 8
        }
        return value
    }

    /**
     * Speaks [text] through the phone's own TTS: exact voice when [voiceId] is a
     * "sys:" id, otherwise the best system voice for the id's language/gender with
     * the role's pitch/rate shaping applied (how old saved "cast:" voices keep
     * their age/gender character without any downloaded model).
     */
    private fun speakViaSystem(voiceId: String?, text: String, fallbackLang: String?, speed: Float, pitch: Float) {
        val lang = VoiceCast.langOfVoiceId(voiceId) ?: fallbackLang
        val gender = VoiceCast.genderOfVoiceId(voiceId)
        val sysId = if (SystemTts.isSystemVoiceId(voiceId)) voiceId else pickSystemVoiceId(lang, gender)
        var effSpeed = speed
        var effPitch = pitch
        if (voiceId != null && voiceId.startsWith(VoiceCast.PREFIX)) {
            val profile = VoiceCast.resolve(voiceId, lang)
            effSpeed *= profile.rate
            effPitch *= profile.pitch
        }
        // sysId may be null (no voice at all): hand the engine the language and
        // let it choose — never a dead end.
        SystemTts.speak(context, sysId, text, effSpeed, effPitch, lang)
    }

    fun previewVoice(voice: FriendlyVoice?, speed: Float = _speed.value, pitch: Float = _pitch.value) {
        stopVoicePreview()
        if (voice == null) return
        _previewingVoiceId.value = voice.id
        if (voice.isSystemVoice) {
            SystemTts.speak(context, voice.id, voice.sampleText, speed, pitch)
            return
        }
        // Saved "cast:" id from an older build: render it with the phone's own voice.
        val lang = VoiceCast.langOfVoiceId(voice.id)
        val sample = lang?.let { PersonaSpec.sampleText(it, VoiceCast.roleOfVoiceId(voice.id) ?: PersonaSpec.YOUNG_MALE) }
            ?: voice.sampleText.ifBlank { "Hello, this is BalaSpeak." }
        speakViaSystem(voice.id, sample, lang, speed, pitch)
    }

    fun previewLanguageVoice(langCode: String, speed: Float = _speed.value, pitch: Float = _pitch.value) {
        stopVoicePreview()
        _previewingVoiceId.value = langCode
        val sysId = pickSystemVoiceId(langCode, null)
        val sample = SystemTts.voicesFlow.value.firstOrNull { it.id == sysId }?.sampleText
            ?: "Hello, this is the voice that is already installed on my phone."
        SystemTts.speak(context, sysId, sample, speed, pitch, langCode)
    }

    fun previewBlock(text: String, voiceName: String?, speed: Float, pitch: Float) {
        val spoken = text.trim()
        if (spoken.isEmpty()) return
        stopVoicePreview()
        _previewingVoiceId.value = voiceName ?: "block"

        if (SystemTts.isSystemVoiceId(voiceName)) {
            SystemTts.speak(context, voiceName, spoken, speed, pitch)
            return
        }

        try {
            val detected = LanguageDetector.detectLanguage(spoken)
            speakViaSystem(voiceName, spoken, detected.code, speed, pitch)
        } catch (e: Throwable) {
            Log.e("BalaSpeakTTS", "Error previewing block: ${e.message}", e)
            _previewingVoiceId.value = null
        }
    }

    fun stopVoicePreview() {
        if (_previewingVoiceId.value != null) {
            runCatching { SystemTts.stop() }
            _previewingVoiceId.value = null
        }
    }

    fun parseAndLoadText(text: String) {
        fullText = text
        sentences = parseSentencesText(text)
        _totalSentences.value = sentences.size
        _currentSentenceIndex.value = 0
        _highlightRange.value = null
    }

    private fun parseSentencesText(text: String): List<SentenceSpan> {
        if (text.isEmpty()) return emptyList()
        val list = mutableListOf<SentenceSpan>()
        val delimiters = setOf('.', '?', '!', '।', '\n', '\r')
        var start = 0
        var i = 0
        val len = text.length
        while (i < len) {
            val char = text[i]
            if (delimiters.contains(char)) {
                val sentenceText = text.substring(start, i + 1)
                if (sentenceText.trim().isNotEmpty()) {
                    list.add(SentenceSpan(sentenceText, start, i + 1))
                }
                start = i + 1
            }
            i++
        }
        if (start < len) {
            val remaining = text.substring(start)
            if (remaining.trim().isNotEmpty()) {
                list.add(SentenceSpan(remaining, start, len))
            }
        }
        return list
    }

    fun startSpeaking() {
        if (_speechState.value == SpeechState.INITIALIZING) return
        if (sentences.isEmpty()) {
            _speechState.value = SpeechState.READY
            return
        }
        if (_speechState.value == SpeechState.PAUSED) {
            _speechState.value = SpeechState.SPEAKING
            speakCurrentSentence()
        } else {
            _currentSentenceIndex.value = 0
            _speechState.value = SpeechState.SPEAKING
            speakCurrentSentence()
        }
    }

    private fun speakCurrentSentence() {
        val i = _currentSentenceIndex.value
        if (i !in sentences.indices) {
            _speechState.value = SpeechState.READY
            _highlightRange.value = null
            return
        }
        stopSentencePlayer()
        // Everything below assumes we are in SPEAKING: the synth callback and the
        // completion listener both re-check this state before advancing.
        _speechState.value = SpeechState.SPEAKING
        val textToSpeak = sentences[i].text.trim()
        if (textToSpeak.isEmpty()) {
            playNextSentence()
            return
        }
        val voiceName = _selectedVoice.value
        val lang = VoiceCast.langOfVoiceId(voiceName) ?: "en"
        val sysId = if (SystemTts.isSystemVoiceId(voiceName)) voiceName
            else pickSystemVoiceId(lang, VoiceCast.genderOfVoiceId(voiceName))
        var effSpeed = _speed.value
        var effPitch = _pitch.value
        if (voiceName != null && voiceName.startsWith(VoiceCast.PREFIX)) {
            val profile = VoiceCast.resolve(voiceName, lang)
            effSpeed *= profile.rate
            effPitch *= profile.pitch
        }
        val tmp = File(context.cacheDir, "speak_seg_${System.currentTimeMillis()}.wav")
        coroutineScope.launch {
            val ok = SystemTts.synthesizeToWav(context, textToSpeak, sysId, effSpeed, effPitch, tmp)
            if (_speechState.value != SpeechState.SPEAKING || _currentSentenceIndex.value != i) {
                tmp.delete()
                return@launch
            }
            if (ok && tmp.exists() && tmp.length() > 44) {
                val player = android.media.MediaPlayer().apply {
                    setDataSource(tmp.absolutePath)
                    prepare()
                    start()
                    setOnCompletionListener {
                        try { release() } catch (_: Exception) {}
                        if (sentencePlayer === this) sentencePlayer = null
                        tmp.delete()
                        if (_speechState.value == SpeechState.SPEAKING && _currentSentenceIndex.value == i) {
                            playNextSentence()
                        }
                    }
                }
                sentencePlayer = player
            } else {
                tmp.delete()
                _speechState.value = SpeechState.ERROR
            }
        }
    }

    /** Stops the read-aloud MediaPlayer, if one is playing. */
    private fun stopSentencePlayer() {
        val player = sentencePlayer ?: return
        sentencePlayer = null
        runCatching {
            if (player.isPlaying) player.stop()
            player.release()
        }
    }

    private fun playNextSentence() {
        val nextIdx = _currentSentenceIndex.value + 1
        if (nextIdx < sentences.size) {
            _currentSentenceIndex.value = nextIdx
            speakCurrentSentence()
        } else {
            _currentSentenceIndex.value = 0
            _speechState.value = SpeechState.READY
            _highlightRange.value = null
        }
    }

    fun pauseSpeaking() {
        if (_speechState.value == SpeechState.SPEAKING) {
            _speechState.value = SpeechState.PAUSED
            stopSentencePlayer()
            runCatching { SystemTts.stop() }
        }
    }

    fun stopSpeaking() {
        _speechState.value = SpeechState.READY
        _highlightRange.value = null
        _currentSentenceIndex.value = 0
        stopSentencePlayer()
        runCatching { SystemTts.stop() }
    }

    fun skipNext() {
        val nextIdx = _currentSentenceIndex.value + 1
        if (nextIdx < sentences.size) {
            _currentSentenceIndex.value = nextIdx
            if (_speechState.value == SpeechState.SPEAKING) {
                speakCurrentSentence()
            }
        }
    }

    fun skipPrevious() {
        val prevIdx = (_currentSentenceIndex.value - 1).coerceAtLeast(0)
        _currentSentenceIndex.value = prevIdx
        if (_speechState.value == SpeechState.SPEAKING) {
            speakCurrentSentence()
        }
    }

    fun seekToSentence(index: Int) {
        if (index in sentences.indices) {
            _currentSentenceIndex.value = index
            if (_speechState.value == SpeechState.SPEAKING) {
                speakCurrentSentence()
            }
        }
    }

    suspend fun compileSubtitlesToWav(
        subtitles: List<SubtitleEntry>,
        destWavFile: File,
        speed: Float,
        pitch: Float,
        voiceName: String? = null,
        autoFitDuration: Boolean = true,
        perCueVoices: List<String?>? = null,
        onProgress: (Int, Int) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (subtitles.isEmpty()) return@withContext false

        val voiced = if (perCueVoices != null && perCueVoices.size == subtitles.size) {
            subtitles.mapIndexed { index, entry -> entry to perCueVoices[index] }
                .sortedBy { it.first.startTimeMs }
        } else {
            null
        }
        val sortedSubtitles = voiced?.map { it.first } ?: subtitles.sortedBy { it.startTimeMs }
        val sortedVoices = voiced?.map { it.second }
        val tempDir = File(context.cacheDir, "sub_batch_${System.currentTimeMillis()}")
        tempDir.mkdirs()

        val sampleText = sortedSubtitles.take(10).joinToString(" ") { it.text }
        val detected = LanguageDetector.detectLanguage(sampleText)

        val total = sortedSubtitles.size
        val tempFilesList = ArrayList<File>(total)
        repeat(total) { tempFilesList.add(File("")) }

        val candidates = sortedVoices ?: List(total) { voiceName }

        // Phone TTS only: every segment goes through the device's own voices.
        // "cast:" ids (saved in older builds) are matched to the best system voice
        // for their language + gender and keep the role's pitch/rate shaping.
        var consecutiveMisses = 0
        for (i in sortedSubtitles.indices) {
            yield()
            val textTrimmed = sortedSubtitles[i].text.trim()
            if (textTrimmed.isEmpty()) {
                onProgress(i + 1, total)
                continue
            }
            val wanted = candidates[i]
            val lang = VoiceCast.langOfVoiceId(wanted) ?: detected.code
            val sysId = if (SystemTts.isSystemVoiceId(wanted)) wanted
                else pickSystemVoiceId(lang, VoiceCast.genderOfVoiceId(wanted))
            if (sysId == null) {
                onProgress(i + 1, total)
                continue
            }
            var effSpeed = speed
            var effPitch = pitch
            if (wanted != null && wanted.startsWith(VoiceCast.PREFIX)) {
                val profile = VoiceCast.resolve(wanted, lang)
                effSpeed *= profile.rate
                effPitch *= profile.pitch
            }
            val segmentWav = File(tempDir, "seg_$i.wav")
            var ok = SystemTts.synthesizeToWav(
                context, textTrimmed, sysId, effSpeed, effPitch, segmentWav, lang
            )
            if (!ok) {
                // One silent line must not kill the whole job: bounce the engine when
                // it looks wedged, then give this line one more try with the engine's
                // own default voice (a missing network voice is the usual culprit).
                SystemTts.restartIfWedged(context)
                ok = SystemTts.synthesizeToWav(
                    context, textTrimmed, null, effSpeed, effPitch, segmentWav, lang
                )
            }
            if (ok && segmentWav.exists() && segmentWav.length() >= 44) {
                tempFilesList[i] = segmentWav
                consecutiveMisses = 0
            } else {
                consecutiveMisses++
                if (consecutiveMisses >= 6 && tempFilesList.none { it.exists() && it.length() >= 44 }) {
                    // The engine is not coming back — fail fast instead of grinding
                    // through every remaining line for hours.
                    Log.w("BalaSpeakTTS", "voice engine went silent for 6 lines in a row — aborting this task")
                    tempDir.deleteRecursively()
                    return@withContext false
                }
            }
            onProgress(i + 1, total)
        }
        if (tempFilesList.none { it.exists() && it.length() >= 44 }) {
            tempDir.deleteRecursively()
            return@withContext false
        }

        val successCount = tempFilesList.count { it.exists() && it.length() >= 44 }
        if (successCount == 0) {
            tempDir.deleteRecursively()
            return@withContext false
        }

        val sampleWav = tempFilesList.first { it.exists() && it.length() >= 44 }
        val headerBuffer = ByteArray(44)
        FileInputStream(sampleWav).use { fis -> fis.read(headerBuffer) }
        val channels = ByteBuffer.wrap(headerBuffer, 22, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt().coerceIn(1, 2)
        val sampleRate = ByteBuffer.wrap(headerBuffer, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int.coerceIn(8000, 48000)
        val bitsPerSample = ByteBuffer.wrap(headerBuffer, 34, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt().coerceIn(8, 32)
        val blockAlign = channels * (bitsPerSample / 8)

        val lastCard = sortedSubtitles.last()
        val totalDurationMs = lastCard.endTimeMs + 3500L
        val totalFrames = (totalDurationMs * sampleRate) / 1000L
        val totalPcmBytes = totalFrames * blockAlign

        val raf = RandomAccessFile(destWavFile, "rw")
        raf.setLength(0L)
        writeWavHeader(raf, totalPcmBytes, sampleRate, channels, bitsPerSample)
        raf.setLength(44L + totalPcmBytes)

        for (i in sortedSubtitles.indices) {
            val card = sortedSubtitles[i]
            val segmentWav = tempFilesList[i]
            if (!segmentWav.exists() || segmentWav.length() < 44) continue
            val countShorts = ((segmentWav.length() - 44) / 2).toInt()
            if (countShorts <= 0) continue
            val pcmShorts = ShortArray(countShorts)
            FileInputStream(segmentWav).use { fis ->
                fis.skip(44)
                val rawBuffer = ByteArray(countShorts * 2)
                var read = 0
                while (read < rawBuffer.size) {
                    val r = fis.read(rawBuffer, read, rawBuffer.size - read)
                    if (r <= 0) break
                    read += r
                }
                ByteBuffer.wrap(rawBuffer, 0, read).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcmShorts, 0, read / 2)
            }
            val spokenShorts = if (bitsPerSample == 16) trimEdgeSilence(pcmShorts, channels, sampleRate) else pcmShorts
            val originalDurationMs = ((spokenShorts.size.toLong() * 1000L) / (sampleRate * channels)).toLong()
            val nextCardStartMs = if (i + 1 < sortedSubtitles.size) sortedSubtitles[i + 1].startTimeMs else (card.endTimeMs + 2500L)
            val availableWindowMs = (nextCardStartMs - card.startTimeMs).coerceAtLeast(300L)
            val cardDurationMs = (card.endTimeMs - card.startTimeMs).coerceAtLeast(300L)
            val maxAllowedDurationMs = minOf(availableWindowMs, maxOf(cardDurationMs, 750L))
            val processedShorts = if (autoFitDuration && originalDurationMs > maxAllowedDurationMs) {
                val speedFactor = (originalDurationMs.toDouble() / maxAllowedDurationMs.toDouble()).coerceIn(1.0, 2.4)
                timeStretchWSOLA(spokenShorts, speedFactor, sampleRate, channels)
            } else {
                spokenShorts
            }
            val startFrame = (card.startTimeMs * sampleRate) / 1000L
            val startByteOffset = 44L + startFrame * blockAlign
            val existingBytes = ByteArray(processedShorts.size * 2)
            raf.seek(startByteOffset)
            val bytesRead = raf.read(existingBytes)
            val existingShorts = ShortArray(processedShorts.size)
            if (bytesRead > 0) {
                ByteBuffer.wrap(existingBytes, 0, bytesRead).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(existingShorts, 0, bytesRead / 2)
            }
            val mixedShorts = ShortArray(processedShorts.size)
            for (s in processedShorts.indices) {
                val s1 = existingShorts[s].toInt()
                val s2 = processedShorts[s].toInt()
                mixedShorts[s] = if (autoFitDuration) {
                    // Auto-Adjust ON: lines are squeezed to fit, so an overlap is
                    // intentional — blend both.
                    (s1 + s2).coerceIn(-32768, 32767).toShort()
                } else {
                    // Auto-Adjust OFF: every line keeps its natural pace even if it
                    // runs past its subtitle window. Where two lines would collide the
                    // newer one wins, so the track stays intelligible instead of
                    // playing two voices on top of each other.
                    s2.toShort()
                }
            }
            val outBytes = ByteArray(mixedShorts.size * 2)
            ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(mixedShorts)
            raf.seek(startByteOffset)
            raf.write(outBytes)
        }
        val finalAudioLen = (raf.length() - 44L).coerceAtLeast(totalPcmBytes)
        writeWavHeader(raf, finalAudioLen, sampleRate, channels, bitsPerSample)
        raf.close()
        tempDir.deleteRecursively()
        return@withContext true
    }

    private fun trimEdgeSilence(pcm: ShortArray, channels: Int, sampleRate: Int): ShortArray {
        if (channels <= 0 || pcm.size < channels * 8) return pcm
        val frames = pcm.size / channels
        val threshold = 480
        fun loud(frame: Int): Boolean {
            val base = frame * channels
            var peak = 0
            for (c in 0 until channels) {
                val value = kotlin.math.abs(pcm[base + c].toInt())
                if (value > peak) peak = value
            }
            return peak >= threshold
        }
        var start = 0
        while (start < frames && !loud(start)) start++
        var end = frames - 1
        while (end > start && !loud(end)) end--
        if (end - start < frames / 10) return pcm
        val pad = (sampleRate * 0.04).toInt().coerceAtLeast(1)
        val from = (start - pad).coerceAtLeast(0)
        val to = (end + pad + 1).coerceAtMost(frames)
        if (from == 0 && to == frames) return pcm
        return pcm.copyOfRange(from * channels, to * channels)
    }

    private fun timeStretchWSOLA(
        input: ShortArray,
        speedRatio: Double,
        sampleRate: Int,
        channels: Int
    ): ShortArray {
        if (speedRatio in 0.98..1.02 || input.isEmpty() || channels <= 0) return input
        val winSizeSamples = ((sampleRate * 0.025).toInt() / 2) * 2
        val winSize = winSizeSamples.coerceIn(128, 2048)
        val synthHop = winSize / 2
        val maxDelta = winSize / 4
        val numFramesIn = input.size / channels
        val numFramesOutEstimate = (numFramesIn / speedRatio).toInt() + winSize
        val output = ShortArray(numFramesOutEstimate * channels)
        val overlapWeights = FloatArray(numFramesOutEstimate)
        val window = FloatArray(winSize) { i ->
            (0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / (winSize - 1)))).toFloat()
        }
        var inPos = 0.0
        var outPos = 0
        while (inPos + winSize + maxDelta < numFramesIn && outPos + winSize < numFramesOutEstimate) {
            val targetIn = inPos.toInt()
            var bestOffset = 0
            if (outPos > 0 && synthHop < winSize) {
                var bestCorr = Long.MIN_VALUE
                for (delta in -maxDelta..maxDelta) {
                    val candidateIn = targetIn + delta
                    if (candidateIn < 0 || candidateIn + winSize > numFramesIn) continue
                    var corr = 0L
                    val step = if (winSize > 512) 2 else 1
                    for (k in 0 until winSize step step) {
                        val inIdx = (candidateIn + k) * channels
                        val outIdx = (outPos + k) * channels
                        val inSample = input[inIdx].toLong()
                        val outSample = output[outIdx].toLong()
                        corr += inSample * outSample
                    }
                    if (corr > bestCorr) {
                        bestCorr = corr
                        bestOffset = delta
                    }
                }
            }
            val chosenIn = (targetIn + bestOffset).coerceIn(0, numFramesIn - winSize)
            for (k in 0 until winSize) {
                val w = window[k]
                val fOut = outPos + k
                if (fOut >= numFramesOutEstimate) break
                for (c in 0 until channels) {
                    val inVal = input[(chosenIn + k) * channels + c].toFloat() * w
                    val outIdx = fOut * channels + c
                    val currVal = output[outIdx].toFloat() + inVal
                    output[outIdx] = currVal.coerceIn(-32768f, 32767f).toInt().toShort()
                }
                overlapWeights[fOut] += w
            }
            inPos += synthHop * speedRatio
            outPos += synthHop
        }
        val finalLength = minOf(outPos + winSize / 2, numFramesOutEstimate)
        val result = ShortArray(finalLength * channels)
        for (f in 0 until finalLength) {
            val weight = overlapWeights[f]
            val norm = if (weight > 0.01f) 1.0f / weight else 1.0f
            for (c in 0 until channels) {
                val idx = f * channels + c
                val normalized = (output[idx].toFloat() * norm).coerceIn(-32768f, 32767f)
                result[idx] = normalized.toInt().toShort()
            }
        }
        return result
    }

    private fun writeWavHeader(
        outStream: RandomAccessFile,
        totalAudioLen: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        val totalDataLen = totalAudioLen + 36
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        outStream.seek(0)
        outStream.writeBytes("RIFF")
        outStream.write(intToByteArray(totalDataLen.toInt()), 0, 4)
        outStream.writeBytes("WAVE")
        outStream.writeBytes("fmt ")
        outStream.write(intToByteArray(16), 0, 4)
        outStream.write(shortToByteArray(1.toShort()), 0, 2)
        outStream.write(shortToByteArray(channels.toShort()), 0, 2)
        outStream.write(intToByteArray(sampleRate), 0, 4)
        outStream.write(intToByteArray(byteRate), 0, 4)
        outStream.write(shortToByteArray(blockAlign.toShort()), 0, 2)
        outStream.write(shortToByteArray(bitsPerSample.toShort()), 0, 2)
        outStream.writeBytes("data")
        outStream.write(intToByteArray(totalAudioLen.toInt()), 0, 4)
    }

    private fun intToByteArray(value: Int): ByteArray {
        return byteArrayOf(
            (value and 0xff).toByte(),
            ((value shr 8) and 0xff).toByte(),
            ((value shr 16) and 0xff).toByte(),
            ((value shr 24) and 0xff).toByte()
        )
    }

    private fun shortToByteArray(value: Short): ByteArray {
        return byteArrayOf(
            (value.toInt() and 0xff).toByte(),
            ((value.toInt() shr 8) and 0xff).toByte()
        )
    }

    fun shutdown() {
        stopSentencePlayer()
        runCatching { SystemTts.stop() }
    }
}
