package app.bookera.data.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.SpeechController
import app.bookera.core.contracts.SpeechState
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SleepTimerMode(val durationMs: Long?) {
    OFF(null),
    MINUTES_15(15L * 60_000L),
    MINUTES_30(30L * 60_000L),
    MINUTES_60(60L * 60_000L),
    END_OF_CHAPTER(null)
}

data class SpeechSessionState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val fileHash: String? = null,
    val unitIndex: Int = 0,
    val unitHref: String? = null,
    val sentences: List<SpokenSentence> = emptyList(),
    val currentSentenceIndex: Int = 0,
    val currentSentence: SpokenSentence? = null,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val sleepTimerMode: SleepTimerMode = SleepTimerMode.OFF,
    val sleepTimerRemainingMs: Long = 0L,
    val activeVoiceLocale: Locale? = null,
    val missingVoiceLocale: Locale? = null,
    val error: String? = null,
    /** Title shown to the user for the book in the media notification. */
    val bookTitle: String? = null,
    /** Title of the chapter/unit currently being read, when the format exposes one. */
    val unitTitle: String? = null
)

interface TtsEngineListener {
    fun onUtteranceStart(utteranceId: String)
    fun onUtteranceDone(utteranceId: String)
    fun onUtteranceError(utteranceId: String)
}

interface TtsEngineAdapter {
    fun initialize(onReady: (Boolean) -> Unit)
    fun setListener(listener: TtsEngineListener)
    fun isLanguageAvailable(locale: Locale): Int
    fun selectVoiceForLocale(locale: Locale): Boolean
    fun setSpeechRate(rate: Float)
    fun setPitch(pitch: Float)
    fun speak(text: String, queueMode: Int, utteranceId: String): Int
    fun stop()
    fun shutdown()
    fun maxSpeechInputLength(): Int = 3500
}

interface AudioFocusController {
    fun requestFocus(onFocusLost: () -> Unit): Boolean
    fun abandonFocus()
}

/**
 * Picks the best on-device voice for [locale], ignoring voices that require a
 * network connection: v1 makes no network calls. Returns null when the engine
 * exposes voices but none of them is a local voice for that language.
 */
internal fun selectLocalVoiceForLocale(
    voices: Collection<Voice>?,
    locale: Locale
): Voice? {
    if (voices == null) return null
    val targetLanguage = locale.language.lowercase(Locale.ROOT)
    return voices
        .asSequence()
        .filter { voice ->
            val voiceLocale = voice.locale ?: return@filter false
            voiceLocale.language.lowercase(Locale.ROOT) == targetLanguage &&
                !voice.isNetworkConnectionRequired
        }
        .sortedWith(
            compareBy<Voice>(
                { it.locale?.country != locale.country },
                { -it.quality }
            )
        )
        .firstOrNull()
}

class AndroidTtsEngineAdapter(
    context: Context
) : TtsEngineAdapter {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var listener: TtsEngineListener? = null
    private var ready = false

    override fun initialize(onReady: (Boolean) -> Unit) {
        if (tts != null) {
            onReady(ready)
            return
        }
        runCatching {
            var engine: TextToSpeech? = null
            engine = TextToSpeech(appContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId != null) listener?.onUtteranceStart(utteranceId)
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null) listener?.onUtteranceDone(utteranceId)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null) listener?.onUtteranceError(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId != null) listener?.onUtteranceError(utteranceId)
                        }
                    })
                }
                onReady(ready)
            }
            tts = engine
        }.onFailure {
            ready = false
            onReady(false)
        }
    }

    override fun setListener(listener: TtsEngineListener) {
        this.listener = listener
    }

    override fun isLanguageAvailable(locale: Locale): Int {
        val engine = tts ?: return TextToSpeech.LANG_NOT_SUPPORTED
        return runCatching { engine.isLanguageAvailable(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
    }

    override fun selectVoiceForLocale(locale: Locale): Boolean {
        val engine = tts ?: return false
        val voices = runCatching { engine.voices }.getOrElse { return false }
        if (voices != null) {
            val matchingVoice = selectLocalVoiceForLocale(voices, locale) ?: return false
            val voiceResult = runCatching { engine.setVoice(matchingVoice) }.getOrDefault(TextToSpeech.ERROR)
            if (voiceResult == TextToSpeech.SUCCESS) return true
            // setVoice can still fail for a known local voice; only accept a
            // setLanguage fallback when the engine confirms it picked a local voice.
            val langResult = runCatching { engine.setLanguage(locale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (langResult < TextToSpeech.LANG_AVAILABLE) return false
            val selectedVoice = runCatching { engine.voice }.getOrNull() ?: return false
            return !selectedVoice.isNetworkConnectionRequired &&
                selectedVoice.locale?.language?.lowercase(Locale.ROOT) ==
                locale.language.lowercase(Locale.ROOT)
        }
        // Engines that do not expose a voice list can only be asked for a language.
        val langResult = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return langResult >= TextToSpeech.LANG_AVAILABLE
    }

    override fun setSpeechRate(rate: Float) {
        runCatching { tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f)) }
    }

    override fun setPitch(pitch: Float) {
        runCatching { tts?.setPitch(pitch.coerceIn(0.5f, 2.0f)) }
    }

    override fun speak(text: String, queueMode: Int, utteranceId: String): Int {
        val engine = tts ?: return TextToSpeech.ERROR
        return runCatching {
            engine.speak(text, queueMode, Bundle.EMPTY, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
    }

    override fun stop() {
        runCatching { tts?.stop() }
    }

    override fun shutdown() {
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }

    override fun maxSpeechInputLength(): Int =
        runCatching { TextToSpeech.getMaxSpeechInputLength() }
            .getOrDefault(3500)
            .coerceIn(200, 3800)
}

class AndroidAudioFocusController(
    context: Context
) : AudioFocusController {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    override fun requestFocus(onFocusLost: () -> Unit): Boolean {
        val am = audioManager ?: return true
        abandonFocus()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { focusChange ->
                when (focusChange) {
                    AudioManager.AUDIOFOCUS_LOSS,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onFocusLost()
                }
            }
            .build()
        focusRequest = req
        val granted = runCatching { am.requestAudioFocus(req) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        return granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun abandonFocus() {
        val am = audioManager ?: return
        val req = focusRequest ?: return
        runCatching { am.abandonAudioFocusRequest(req) }
        focusRequest = null
    }
}

private object NoOpAudioFocusController : AudioFocusController {
    override fun requestFocus(onFocusLost: () -> Unit): Boolean = true
    override fun abandonFocus() = Unit
}

class DefaultSpeechController(
    context: Context? = null,
    private val ttsAdapter: TtsEngineAdapter? = context?.let { AndroidTtsEngineAdapter(it) },
    private val audioFocusController: AudioFocusController = context?.let { AndroidAudioFocusController(it) }
        ?: NoOpAudioFocusController,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val lookaheadCount: Int = DEFAULT_LOOKAHEAD_COUNT,
    /** Optional hook that brings up the background media service when playback starts. */
    private val sessionHost: SpeechSessionHost? = null
) : SpeechController {

    companion object {
        const val DEFAULT_LOOKAHEAD_COUNT = 3
    }

    private val appContext = context?.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    private val _state = MutableStateFlow(SpeechState())
    override val state: StateFlow<SpeechState> = _state.asStateFlow()

    private val _sessionState = MutableStateFlow(SpeechSessionState())
    val sessionState: StateFlow<SpeechSessionState> = _sessionState.asStateFlow()

    private val unitCompletedListeners = mutableMapOf<String, (unitIndex: Int) -> Unit>()

    /** Registers the only listener called when the unit of [fileHash] finishes. */
    fun addUnitCompletedListener(fileHash: String, listener: (unitIndex: Int) -> Unit) {
        unitCompletedListeners[fileHash] = listener
    }

    fun removeUnitCompletedListener(fileHash: String) {
        unitCompletedListeners.remove(fileHash)
    }

    private var isTtsInitialized = false
    private var isTtsInitInProgress = false
    private var isTtsAvailable = true
    private var pendingStartOnInit = false

    private var utteranceGeneration = 0L
    private var enqueuedUpToIndex = -1
    private var activeBatchLanguage: String? = null
    private val utteranceMap = mutableMapOf<String, Pair<Long, Int>>()
    private var unitTotalLength = 0
    private var totalProgressionCalculator: (unitIndex: Int, unitProgression: Double) -> Double = { _, p -> p }

    private var sleepTimerJob: Job? = null
    private var noisyReceiverRegistered = false
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                scope.launch {
                    pause()
                }
            }
        }
    }

    init {
        ttsAdapter?.setListener(object : TtsEngineListener {
            override fun onUtteranceStart(utteranceId: String) {
                scope.launch { handleUtteranceStart(utteranceId) }
            }

            override fun onUtteranceDone(utteranceId: String) {
                scope.launch { handleUtteranceDone(utteranceId) }
            }

            override fun onUtteranceError(utteranceId: String) {
                scope.launch { handleUtteranceError(utteranceId) }
            }
        })
    }

    fun startReadingUnit(
        fileHash: String,
        unitIndex: Int,
        unitHref: String?,
        unitText: String,
        startCharOffset: Int = 0,
        bookLanguage: String? = null,
        unitLanguage: String? = null,
        bookTitle: String? = null,
        unitTitle: String? = null,
        totalProgressionFn: (unitIndex: Int, unitProgression: Double) -> Double = { _, p -> p }
    ) {
        val maxChunk = ttsAdapter?.maxSpeechInputLength() ?: 3500
        val sentences = SpeechSentenceSegmenter.segmentUnit(
            unitText = unitText,
            unitIndex = unitIndex,
            bookLanguage = bookLanguage,
            unitLanguage = unitLanguage,
            maxChunkLength = maxChunk
        )
        if (sentences.isEmpty()) {
            stop()
            return
        }

        val startIdx = SpeechSentenceSegmenter.findSentenceIndexForOffset(sentences, startCharOffset)
        unitTotalLength = unitText.length
        totalProgressionCalculator = totalProgressionFn
        startFromSentenceList(
            fileHash = fileHash,
            unitIndex = unitIndex,
            unitHref = unitHref,
            sentences = sentences,
            startIndex = startIdx,
            bookTitle = bookTitle,
            unitTitle = unitTitle
        )
    }

    fun speakText(fileHash: String, from: Locator, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            stop()
            return
        }
        val sentences = SpeechSentenceSegmenter.segmentUnit(
            unitText = clean,
            unitIndex = 0,
            bookLanguage = null,
            unitLanguage = null,
            maxChunkLength = ttsAdapter?.maxSpeechInputLength() ?: 3500
        )
        if (sentences.isEmpty()) {
            stop()
            return
        }
        unitTotalLength = clean.length
        totalProgressionCalculator = { _, p -> from.totalProgression.coerceIn(0.0, 1.0).takeIf { p == 0.0 } ?: p }
        startFromSentenceList(
            fileHash = fileHash,
            unitIndex = 0,
            unitHref = from.href,
            sentences = sentences,
            startIndex = 0,
            bookTitle = null,
            unitTitle = null
        )
    }

    override fun speak(fileHash: String, from: Locator) {
        val fallback = from.highlight?.takeIf { it.isNotBlank() }
            ?: listOfNotNull(from.textBefore, from.textAfter).joinToString("").trim()
        if (fallback.isEmpty()) {
            _state.value = SpeechState(isSpeaking = false, current = from, error = null)
            return
        }
        speakText(fileHash, from, fallback)
    }

    override fun pause() {
        val session = _sessionState.value
        if (!session.isActive) return
        invalidateQueue()
        runCatching { ttsAdapter?.stop() }
        releaseAudioObservers()
        _sessionState.update {
            it.copy(
                isPlaying = false,
                isPaused = true
            )
        }
        _state.update {
            it.copy(isSpeaking = false)
        }
    }

    override fun resume() {
        val session = _sessionState.value
        if (!session.isActive || session.sentences.isEmpty()) return
        val idx = session.currentSentenceIndex.coerceIn(0, session.sentences.lastIndex)
        beginPlaybackAtIndex(idx)
    }

    fun togglePlayPause() {
        val session = _sessionState.value
        if (!session.isActive) return
        if (session.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    override fun stop() {
        invalidateQueue()
        pendingStartOnInit = false
        cancelSleepTimer()
        runCatching { ttsAdapter?.stop() }
        releaseAudioObservers()
        _sessionState.update {
            SpeechSessionState(
                speechRate = it.speechRate,
                pitch = it.pitch
            )
        }
        _state.value = SpeechState()
    }

    override fun next() {
        val session = _sessionState.value
        if (!session.isActive || session.sentences.isEmpty()) return
        val nextIdx = session.currentSentenceIndex + 1
        if (nextIdx <= session.sentences.lastIndex) {
            if (session.isPlaying) {
                beginPlaybackAtIndex(nextIdx)
            } else {
                updateCurrentSentenceOnly(nextIdx)
            }
        } else {
            val fh = session.fileHash
            val listener = fh?.let { unitCompletedListeners[it] }
            if (fh != null && listener != null && session.sleepTimerMode != SleepTimerMode.END_OF_CHAPTER) {
                listener(session.unitIndex)
            } else {
                stop()
            }
        }
    }

    override fun previous() {
        val session = _sessionState.value
        if (!session.isActive || session.sentences.isEmpty()) return
        val prevIdx = (session.currentSentenceIndex - 1).coerceAtLeast(0)
        if (session.isPlaying) {
            beginPlaybackAtIndex(prevIdx)
        } else {
            updateCurrentSentenceOnly(prevIdx)
        }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        if (kotlin.math.abs(clamped - _sessionState.value.speechRate) < 0.001f) return
        _sessionState.update { it.copy(speechRate = clamped) }
        ttsAdapter?.setSpeechRate(clamped)
        val session = _sessionState.value
        if (session.isActive && session.isPlaying && session.sentences.isNotEmpty()) {
            beginPlaybackAtIndex(session.currentSentenceIndex.coerceIn(0, session.sentences.lastIndex))
        }
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        if (kotlin.math.abs(clamped - _sessionState.value.pitch) < 0.001f) return
        _sessionState.update { it.copy(pitch = clamped) }
        ttsAdapter?.setPitch(clamped)
        val session = _sessionState.value
        if (session.isActive && session.isPlaying && session.sentences.isNotEmpty()) {
            beginPlaybackAtIndex(session.currentSentenceIndex.coerceIn(0, session.sentences.lastIndex))
        }
    }

    fun setSleepTimer(mode: SleepTimerMode) {
        cancelSleepTimer()
        val duration = mode.durationMs ?: 0L
        _sessionState.update {
            it.copy(
                sleepTimerMode = mode,
                sleepTimerRemainingMs = duration
            )
        }
        if (duration > 0L) {
            sleepTimerJob = scope.launch {
                var remaining = duration
                while (remaining > 0L && isActive) {
                    val step = minOf(1_000L, remaining)
                    delay(step)
                    remaining -= step
                    _sessionState.update { state ->
                        if (state.sleepTimerMode == mode) {
                            state.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L))
                        } else {
                            state
                        }
                    }
                }
                if (isActive && _sessionState.value.sleepTimerMode == mode) {
                    pause()
                    _sessionState.update {
                        it.copy(
                            sleepTimerMode = SleepTimerMode.OFF,
                            sleepTimerRemainingMs = 0L
                        )
                    }
                }
            }
        }
    }

    fun dismissMissingVoicePrompt() {
        _sessionState.update { it.copy(missingVoiceLocale = null, error = null) }
        _state.update { it.copy(error = null) }
    }

    fun release() {
        stop()
        unitCompletedListeners.clear()
        runCatching { ttsAdapter?.shutdown() }
        isTtsInitialized = false
        isTtsInitInProgress = false
        scope.cancel()
    }

    private fun startFromSentenceList(
        fileHash: String,
        unitIndex: Int,
        unitHref: String?,
        sentences: List<SpokenSentence>,
        startIndex: Int,
        bookTitle: String? = null,
        unitTitle: String? = null
    ) {
        val safeIdx = startIndex.coerceIn(0, sentences.lastIndex)
        val sentence = sentences[safeIdx]
        val locator = buildLocator(fileHash, unitHref, sentence)
        _sessionState.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                isPaused = false,
                fileHash = fileHash,
                unitIndex = unitIndex,
                unitHref = unitHref,
                sentences = sentences,
                currentSentenceIndex = safeIdx,
                currentSentence = sentence,
                activeVoiceLocale = sentence.locale,
                missingVoiceLocale = null,
                error = null,
                bookTitle = bookTitle,
                unitTitle = unitTitle
            )
        }
        _state.value = SpeechState(isSpeaking = true, current = locator, error = null)
        beginPlaybackAtIndex(safeIdx)
    }

    private fun beginPlaybackAtIndex(startIdx: Int) {
        val session = _sessionState.value
        val sentences = session.sentences
        if (sentences.isEmpty() || startIdx !in sentences.indices) {
            stop()
            return
        }

        val sentence = sentences[startIdx]
        val locator = buildLocator(session.fileHash.orEmpty(), session.unitHref, sentence)
        _sessionState.update {
            it.copy(
                isActive = true,
                isPlaying = true,
                isPaused = false,
                currentSentenceIndex = startIdx,
                currentSentence = sentence,
                activeVoiceLocale = sentence.locale,
                missingVoiceLocale = null,
                error = null
            )
        }
        _state.value = SpeechState(isSpeaking = true, current = locator, error = null)
        sessionHost?.ensureSessionStarted()

        val adapter = ttsAdapter ?: return
        if (!isTtsInitialized) {
            pendingStartOnInit = true
            if (!isTtsInitInProgress) {
                isTtsInitInProgress = true
                adapter.initialize { success ->
                    scope.launch {
                        isTtsInitInProgress = false
                        isTtsAvailable = success
                        isTtsInitialized = success
                        if (!success) {
                            val locale = _sessionState.value.currentSentence?.locale ?: Locale.getDefault()
                            handleMissingVoice(locale)
                            return@launch
                        }
                        if (pendingStartOnInit && _sessionState.value.isPlaying) {
                            pendingStartOnInit = false
                            val currentIdx = _sessionState.value.currentSentenceIndex
                            startQueueOnReadyEngine(currentIdx)
                        }
                    }
                }
            }
            return
        }

        startQueueOnReadyEngine(startIdx)
    }

    private fun startQueueOnReadyEngine(startIdx: Int) {
        val adapter = ttsAdapter ?: return
        val session = _sessionState.value
        val sentences = session.sentences
        if (!session.isPlaying || startIdx !in sentences.indices) return

        val firstSentence = sentences[startIdx]
        val availability = adapter.isLanguageAvailable(firstSentence.locale)
        if (availability == TextToSpeech.LANG_MISSING_DATA ||
            availability == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            handleMissingVoice(firstSentence.locale)
            return
        }

        val focusGranted = audioFocusController.requestFocus {
            scope.launch { pause() }
        }
        if (!focusGranted) {
            pause()
            return
        }
        registerNoisyReceiverIfNeeded()

        invalidateQueue()
        adapter.setSpeechRate(session.speechRate)
        adapter.setPitch(session.pitch)
        if (!adapter.selectVoiceForLocale(firstSentence.locale)) {
            handleVoiceUnavailable(firstSentence.locale)
            return
        }

        activeBatchLanguage = firstSentence.locale.language.lowercase(Locale.ROOT)
        enqueuedUpToIndex = startIdx - 1
        enqueueLookahead(startIdx, flushFirst = true)
        if (enqueuedUpToIndex < startIdx) {
            handleSpeakFailed()
        }
    }

    private fun enqueueLookahead(fromIndex: Int, flushFirst: Boolean) {
        val adapter = ttsAdapter ?: return
        val session = _sessionState.value
        if (!session.isPlaying) return
        val sentences = session.sentences
        val batchLang = activeBatchLanguage ?: return

        val currentIdx = session.currentSentenceIndex
        val maxTargetIdx = (currentIdx + lookaheadCount - 1).coerceAtMost(sentences.lastIndex)
        var nextToEnqueue = maxOf(fromIndex, enqueuedUpToIndex + 1)
        var usedFlush = false

        while (nextToEnqueue <= maxTargetIdx) {
            val candidate = sentences[nextToEnqueue]
            val candidateLang = candidate.locale.language.lowercase(Locale.ROOT)
            // Stop lookahead at language switch boundary so changing TTS voice doesn't affect prior queued utterances
            if (candidateLang != batchLang) {
                break
            }
            val queueMode = if (flushFirst && !usedFlush) {
                usedFlush = true
                TextToSpeech.QUEUE_FLUSH
            } else {
                TextToSpeech.QUEUE_ADD
            }
            val utteranceId = "bookera_${utteranceGeneration}_${nextToEnqueue}_${UUID.randomUUID()}"
            utteranceMap[utteranceId] = utteranceGeneration to nextToEnqueue
            val status = adapter.speak(candidate.text, queueMode, utteranceId)
            if (status != TextToSpeech.SUCCESS) {
                utteranceMap.remove(utteranceId)
                break
            }
            enqueuedUpToIndex = nextToEnqueue
            nextToEnqueue++
        }
    }

    private fun handleUtteranceStart(utteranceId: String) {
        val entry = utteranceMap[utteranceId] ?: return
        val (gen, sentenceIdx) = entry
        if (gen != utteranceGeneration) return

        val session = _sessionState.value
        if (!session.isActive || !session.isPlaying) return
        val sentence = session.sentences.getOrNull(sentenceIdx) ?: return
        val locator = buildLocator(session.fileHash.orEmpty(), session.unitHref, sentence)

        _sessionState.update {
            it.copy(
                currentSentenceIndex = sentenceIdx,
                currentSentence = sentence,
                activeVoiceLocale = sentence.locale
            )
        }
        _state.value = SpeechState(isSpeaking = true, current = locator, error = null)

        // Top up lookahead queue with remaining same-language sentences
        enqueueLookahead(enqueuedUpToIndex + 1, flushFirst = false)
    }

    private fun handleUtteranceDone(utteranceId: String) {
        val entry = utteranceMap.remove(utteranceId) ?: return
        val (gen, sentenceIdx) = entry
        if (gen != utteranceGeneration) return

        val session = _sessionState.value
        if (!session.isActive || !session.isPlaying) return

        val nextIdx = sentenceIdx + 1
        if (nextIdx >= session.sentences.size) {
            val fh = session.fileHash
            val listener = fh?.let { unitCompletedListeners[it] }
            if (session.sleepTimerMode == SleepTimerMode.END_OF_CHAPTER) {
                stop()
            } else if (fh != null && listener != null) {
                listener(session.unitIndex)
            } else {
                stop()
            }
            return
        }

        // If the next sentence wasn't queued because it crosses a language boundary, switch voice now
        if (nextIdx > enqueuedUpToIndex) {
            val nextSentence = session.sentences[nextIdx]
            val availability = ttsAdapter?.isLanguageAvailable(nextSentence.locale)
                ?: TextToSpeech.LANG_AVAILABLE
            if (availability == TextToSpeech.LANG_MISSING_DATA ||
                availability == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                updateCurrentSentenceOnly(nextIdx)
                handleMissingVoice(nextSentence.locale)
                return
            }
            activeBatchLanguage = nextSentence.locale.language.lowercase(Locale.ROOT)
            if (ttsAdapter?.selectVoiceForLocale(nextSentence.locale) == false) {
                updateCurrentSentenceOnly(nextIdx)
                handleVoiceUnavailable(nextSentence.locale)
                return
            }
            _sessionState.update {
                it.copy(
                    currentSentenceIndex = nextIdx,
                    currentSentence = nextSentence,
                    activeVoiceLocale = nextSentence.locale
                )
            }
            enqueueLookahead(nextIdx, flushFirst = true)
        }
    }

    private fun handleUtteranceError(utteranceId: String) {
        val entry = utteranceMap.remove(utteranceId) ?: return
        val (gen, _) = entry
        if (gen != utteranceGeneration) return
        val locale = _sessionState.value.currentSentence?.locale
        if (locale != null && ttsAdapter != null) {
            val availability = ttsAdapter.isLanguageAvailable(locale)
            if (availability == TextToSpeech.LANG_MISSING_DATA ||
                availability == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                handleMissingVoice(locale)
                return
            }
        }
        pause()
        _sessionState.update { it.copy(error = "tts_playback_error") }
        _state.update { it.copy(error = "tts_playback_error") }
    }

    private fun handleVoiceUnavailable(locale: Locale) {
        invalidateQueue()
        runCatching { ttsAdapter?.stop() }
        releaseAudioObservers()
        _sessionState.update {
            it.copy(
                isPlaying = false,
                isPaused = true,
                missingVoiceLocale = locale,
                error = "voice_unavailable"
            )
        }
        _state.update {
            it.copy(isSpeaking = false, error = "voice_unavailable")
        }
    }

    private fun handleSpeakFailed() {
        invalidateQueue()
        runCatching { ttsAdapter?.stop() }
        releaseAudioObservers()
        _sessionState.update {
            it.copy(
                isPlaying = false,
                isPaused = true,
                error = "speak_failed"
            )
        }
        _state.update {
            it.copy(isSpeaking = false, error = "speak_failed")
        }
    }

    private fun handleMissingVoice(locale: Locale) {
        invalidateQueue()
        runCatching { ttsAdapter?.stop() }
        releaseAudioObservers()
        val tag = locale.toLanguageTag()
        _sessionState.update {
            it.copy(
                isPlaying = false,
                isPaused = true,
                missingVoiceLocale = locale,
                error = "missing_voice:$tag"
            )
        }
        _state.update {
            it.copy(isSpeaking = false, error = "missing_voice:$tag")
        }
    }

    private fun updateCurrentSentenceOnly(idx: Int) {
        val session = _sessionState.value
        val sentence = session.sentences.getOrNull(idx) ?: return
        val locator = buildLocator(session.fileHash.orEmpty(), session.unitHref, sentence)
        _sessionState.update {
            it.copy(
                currentSentenceIndex = idx,
                currentSentence = sentence,
                activeVoiceLocale = sentence.locale
            )
        }
        _state.update { it.copy(current = locator) }
    }

    private fun buildLocator(
        fileHash: String,
        unitHref: String?,
        sentence: SpokenSentence
    ): Locator {
        val len = unitTotalLength.coerceAtLeast(sentence.endOffset).coerceAtLeast(1)
        val unitProg = (sentence.startOffset.toDouble() / len.toDouble()).coerceIn(0.0, 1.0)
        return Locator(
            fileHash = fileHash,
            href = unitHref,
            charOffset = sentence.startOffset,
            progression = unitProg,
            totalProgression = totalProgressionCalculator(sentence.unitIndex, unitProg),
            highlight = sentence.text
        )
    }

    private fun invalidateQueue() {
        utteranceGeneration++
        utteranceMap.clear()
        enqueuedUpToIndex = -1
        activeBatchLanguage = null
    }

    private fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
    }

    private fun registerNoisyReceiverIfNeeded() {
        val ctx = appContext ?: return
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                ctx,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_EXPORTED
            )
            noisyReceiverRegistered = true
        }
    }

    private fun releaseAudioObservers() {
        audioFocusController.abandonFocus()
        val ctx = appContext ?: return
        if (noisyReceiverRegistered) {
            runCatching { ctx.unregisterReceiver(noisyReceiver) }
            noisyReceiverRegistered = false
        }
    }
}
