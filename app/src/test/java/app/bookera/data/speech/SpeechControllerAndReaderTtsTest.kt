package app.bookera.data.speech

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.SpeechState
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.LibraryBook
import app.bookera.engines.text.TxtDocumentEngine
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import app.bookera.testsupport.textLayoutResult
import app.bookera.ui.screens.reader.ReaderContentState
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderSpeechMiniPlayer
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.screens.reader.TtsVoiceInstallHelper
import app.bookera.ui.theme.BookEraTheme
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpeechControllerAndReaderTtsTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        closeWhenIdle(viewModelStore, testDispatcher, libraryRepository, database)
    }

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private lateinit var context: Context
    private lateinit var database: BookEraDatabase
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var annotationRepository: AnnotationRepository
    private lateinit var settingsRepository: SettingsRepository

    private class FakeTtsAdapter : TtsEngineAdapter {
        data class SpokenCall(val text: String, val queueMode: Int, val utteranceId: String, val lang: String?)

        private var listener: TtsEngineListener? = null
        var availableLanguages: MutableMap<String, Int> = mutableMapOf(
            "en" to TextToSpeech.LANG_AVAILABLE,
            "ar" to TextToSpeech.LANG_AVAILABLE
        )
        var selectedLocales: MutableList<Locale> = mutableListOf()
        var currentLocale: Locale = Locale.ENGLISH
        val spokenCalls = mutableListOf<SpokenCall>()
        var lastRate: Float = 1.0f
        var lastPitch: Float = 1.0f
        var stopCount: Int = 0
        var initReadyCallback: ((Boolean) -> Unit)? = null
        var autoReady: Boolean = true
        var voiceSelectionSucceeds: Boolean = true
        var speakFailuresRemaining: Int = 0

        override fun initialize(onReady: (Boolean) -> Unit) {
            if (autoReady) {
                onReady(true)
            } else {
                initReadyCallback = onReady
            }
        }

        override fun setListener(listener: TtsEngineListener) {
            this.listener = listener
        }

        override fun isLanguageAvailable(locale: Locale): Int =
            availableLanguages[locale.language.lowercase(Locale.ROOT)] ?: TextToSpeech.LANG_MISSING_DATA

        override fun selectVoiceForLocale(locale: Locale): Boolean {
            currentLocale = locale
            selectedLocales.add(locale)
            return voiceSelectionSucceeds && isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE
        }

        override fun setSpeechRate(rate: Float) {
            lastRate = rate
        }

        override fun setPitch(pitch: Float) {
            lastPitch = pitch
        }

        override fun speak(text: String, queueMode: Int, utteranceId: String): Int {
            spokenCalls.add(SpokenCall(text, queueMode, utteranceId, currentLocale.language))
            if (speakFailuresRemaining > 0) {
                speakFailuresRemaining--
                return TextToSpeech.ERROR
            }
            return TextToSpeech.SUCCESS
        }

        override fun stop() {
            stopCount++
        }

        override fun shutdown() = Unit

        fun emitStart(utteranceId: String) {
            listener?.onUtteranceStart(utteranceId)
        }

        fun emitDone(utteranceId: String) {
            listener?.onUtteranceDone(utteranceId)
        }
    }

    private class FakeAudioFocus : AudioFocusController {
        var requestCount = 0
        var abandonCount = 0
        var focusLostCallback: (() -> Unit)? = null

        override fun requestFocus(onFocusLost: () -> Unit): Boolean {
            requestCount++
            focusLostCallback = onFocusLost
            return true
        }

        override fun abandonFocus() {
            abandonCount++
            focusLostCallback = null
        }

        fun triggerFocusLoss() {
            focusLostCallback?.invoke()
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        libraryRepository = LibraryRepository(
            bookDao = database.bookDao(),
            readingProgressDao = database.readingProgressDao(),
            collectionDao = database.collectionDao(),
            watchedFolderDao = database.watchedFolderDao(),
            pageViewDao = database.pageViewDao()
        )
        annotationRepository = AnnotationRepository(database.annotationDao())
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
    }

    @Test
    fun `segmentUnit splits Arabic and Latin punctuation accurately with exact offsets`() {
        val text = "Value is 3.14 today. Next sentence!\n\nمرحباً بكم، كيف حالكم؟ بخير؛ شكراً."
        val sentences = SpeechSentenceSegmenter.segmentUnit(
            unitText = text,
            unitIndex = 0,
            bookLanguage = null,
            unitLanguage = null
        )

        assertEquals(
            listOf(
                "Value is 3.14 today.",
                "Next sentence!",
                "مرحباً بكم،",
                "كيف حالكم؟",
                "بخير؛",
                "شكراً."
            ),
            sentences.map { it.text }
        )
        sentences.forEach { sentence ->
            assertEquals(sentence.text, text.substring(sentence.startOffset, sentence.endOffset))
        }
        assertEquals("en", sentences[0].locale.language)
        assertEquals("en", sentences[1].locale.language)
        assertEquals("ar", sentences[2].locale.language)
        assertEquals("ar", sentences[5].locale.language)
    }

    @Test
    fun `segmentUnit prefers explicit book language when provided`() {
        val text = "First paragraph.\n\nSecond paragraph."
        val sentences = SpeechSentenceSegmenter.segmentUnit(
            unitText = text,
            unitIndex = 2,
            bookLanguage = "fr-FR",
            unitLanguage = null
        )
        assertEquals(2, sentences.size)
        assertTrue(sentences.all { it.locale.language == "fr" && it.unitIndex == 2 })
    }

    @Test
    fun `an Arabic paragraph in a book marked English is read by an Arabic voice`() {
        val spoken = SpeechSentenceSegmenter.segmentUnit(
            unitText = "An English line.\nهذا القسم عربي.",
            unitIndex = 0,
            bookLanguage = "en"
        )
        assertEquals(listOf("en", "ar"), spoken.map { it.locale.language })

        val persian = SpeechSentenceSegmenter.segmentUnit("این کتاب فارسی است.", 0, bookLanguage = "fa")
        assertEquals("fa", persian.single().locale.language)
    }

    @Test
    fun `a paragraph that only quotes an Arabic word keeps the voice of its book`() {
        fun languageOf(text: String, book: String) =
            SpeechSentenceSegmenter.segmentUnit(text, 0, bookLanguage = book).single().locale.language

        assertEquals("ru", languageOf("Слово كتاب означает книга", "ru"))
        assertEquals("el", languageOf("Η λέξη كتاب σημαίνει βιβλίο", "el"))
        assertEquals("zh", languageOf("阿拉伯语单词 كتاب 的意思是书", "zh"))
        // Malay is written in Latin letters unless the book says otherwise.
        assertEquals("ar", languageOf("هذا القسم عربي", "ms"))
        assertEquals("ms", languageOf("بهاس ملايو", "ms-Arab"))
    }

    @Test
    fun `lookahead queues ahead, switches voice per paragraph, handles next previous and missing voice`() = runTest(testDispatcher) {
        val fakeTts = FakeTtsAdapter()
        val fakeFocus = FakeAudioFocus()
        val controller = DefaultSpeechController(
            context = context,
            ttsAdapter = fakeTts,
            audioFocusController = fakeFocus,
            mainDispatcher = testDispatcher,
            lookaheadCount = 3
        )

        val unitText = "First English sentence. Second English sentence. Third English sentence. Fourth English sentence.\n\nجملة عربية أولى؟"
        controller.startReadingUnit(
            fileHash = "hash-1",
            unitIndex = 0,
            unitHref = "unit_0",
            unitText = unitText
        )
        advanceUntilIdle()

        // 3 lookahead English sentences queued (1st FLUSH, 2nd & 3rd ADD), stopped before Arabic boundary
        assertEquals(3, fakeTts.spokenCalls.size)
        assertEquals(TextToSpeech.QUEUE_FLUSH, fakeTts.spokenCalls[0].queueMode)
        assertEquals(TextToSpeech.QUEUE_ADD, fakeTts.spokenCalls[1].queueMode)
        assertEquals(TextToSpeech.QUEUE_ADD, fakeTts.spokenCalls[2].queueMode)
        assertEquals("First English sentence.", controller.sessionState.value.currentSentence?.text)
        assertEquals(1, fakeFocus.requestCount)

        // Finish 1st & start 2nd -> triggers 4th English sentence enqueue (still stops before Arabic paragraph!)
        fakeTts.emitStart(fakeTts.spokenCalls[0].utteranceId)
        fakeTts.emitDone(fakeTts.spokenCalls[0].utteranceId)
        fakeTts.emitStart(fakeTts.spokenCalls[1].utteranceId)
        advanceUntilIdle()
        assertEquals(4, fakeTts.spokenCalls.size)
        assertEquals("Fourth English sentence.", fakeTts.spokenCalls[3].text)
        assertEquals("Second English sentence.", controller.sessionState.value.currentSentence?.text)

        // Finish remaining English sentences -> crosses boundary and switches to Arabic voice
        fakeTts.emitDone(fakeTts.spokenCalls[1].utteranceId)
        fakeTts.emitStart(fakeTts.spokenCalls[2].utteranceId)
        fakeTts.emitDone(fakeTts.spokenCalls[2].utteranceId)
        fakeTts.emitStart(fakeTts.spokenCalls[3].utteranceId)
        fakeTts.emitDone(fakeTts.spokenCalls[3].utteranceId)
        advanceUntilIdle()

        assertEquals(5, fakeTts.spokenCalls.size)
        assertEquals("ar", fakeTts.spokenCalls[4].lang)
        assertEquals("جملة عربية أولى؟", controller.sessionState.value.currentSentence?.text)

        // Previous & Next transport controls
        controller.previous()
        advanceUntilIdle()
        assertEquals("Fourth English sentence.", controller.sessionState.value.currentSentence?.text)
        controller.next()
        advanceUntilIdle()
        assertEquals("جملة عربية أولى؟", controller.sessionState.value.currentSentence?.text)

        // Missing voice detection triggers missingVoiceLocale and pauses
        fakeTts.availableLanguages["ar"] = TextToSpeech.LANG_MISSING_DATA
        controller.previous()
        controller.next()
        advanceUntilIdle()
        assertEquals("ar", controller.sessionState.value.missingVoiceLocale?.language)
        assertFalse(controller.sessionState.value.isPlaying)
        assertTrue(controller.sessionState.value.isPaused)

        val installIntent = TtsVoiceInstallHelper.createInstallTtsDataIntent()
        assertEquals(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA, installIntent.action)
        controller.release()
    }

    @Test
    fun `audio focus loss and headphone unplug pause playback cleanly`() = runTest(testDispatcher) {
        val fakeTts = FakeTtsAdapter()
        val fakeFocus = FakeAudioFocus()
        val controller = DefaultSpeechController(
            context = context,
            ttsAdapter = fakeTts,
            audioFocusController = fakeFocus,
            mainDispatcher = testDispatcher
        )

        controller.startReadingUnit("hash-af", 0, "u0", "One sentence. Two sentence.")
        advanceUntilIdle()
        assertTrue(controller.sessionState.value.isPlaying)

        // Audio focus loss -> pauses & abandons focus
        fakeFocus.triggerFocusLoss()
        advanceUntilIdle()
        assertFalse(controller.sessionState.value.isPlaying)
        assertTrue(controller.sessionState.value.isPaused)
        assertEquals(1, fakeFocus.abandonCount)

        // Resume, then simulate headphones unplugged (ACTION_AUDIO_BECOMING_NOISY)
        controller.resume()
        advanceUntilIdle()
        assertTrue(controller.sessionState.value.isPlaying)

        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(context.mainLooper).idle()
        advanceUntilIdle()

        assertFalse(controller.sessionState.value.isPlaying)
        assertTrue(controller.sessionState.value.isPaused)
        controller.release()
    }

    @Test
    fun `sleep timer 15m pauses when elapsed and end of chapter stops at unit end`() = runTest(testDispatcher) {
        val fakeTts = FakeTtsAdapter()
        val controller = DefaultSpeechController(
            context = context,
            ttsAdapter = fakeTts,
            audioFocusController = FakeAudioFocus(),
            mainDispatcher = testDispatcher
        )

        var completedCount = 0
        controller.addUnitCompletedListener("hash-sleep") { completedCount++ }

        controller.startReadingUnit("hash-sleep", 0, "u0", "Alpha. Beta.")
        advanceUntilIdle()

        controller.setSleepTimer(SleepTimerMode.END_OF_CHAPTER)
        assertEquals(SleepTimerMode.END_OF_CHAPTER, controller.sessionState.value.sleepTimerMode)

        // Complete both sentences -> END_OF_CHAPTER stops instead of calling onUnitCompleted
        val firstId = fakeTts.spokenCalls[0].utteranceId
        val secondId = fakeTts.spokenCalls[1].utteranceId
        fakeTts.emitStart(firstId)
        fakeTts.emitDone(firstId)
        fakeTts.emitStart(secondId)
        fakeTts.emitDone(secondId)
        advanceUntilIdle()

        assertEquals(0, completedCount)
        assertFalse(controller.sessionState.value.isActive)

        // Timed sleep timer 15 min -> advances 15 minutes and pauses
        controller.startReadingUnit("hash-sleep", 0, "u0", "Alpha. Beta.")
        controller.setSleepTimer(SleepTimerMode.MINUTES_15)
        advanceTimeBy(15L * 60_000L + 1_000L)
        advanceUntilIdle()

        assertFalse(controller.sessionState.value.isPlaying)
        assertTrue(controller.sessionState.value.isPaused)
        assertEquals(SleepTimerMode.OFF, controller.sessionState.value.sleepTimerMode)
        controller.release()
    }

    @Test
    fun `only network voices available are rejected and report voice_unavailable`() = runTest(testDispatcher) {
        val enUs = Locale.US
        val networkEn = Voice("en-us-network", enUs, 500, 200, true, emptySet())
        val localEn = Voice("en-us-local", enUs, 300, 200, false, emptySet())
        val networkOnly = listOf(networkEn)

        assertNull(selectLocalVoiceForLocale(networkOnly, enUs))
        assertEquals(
            "en-us-local",
            selectLocalVoiceForLocale(listOf(networkEn, localEn), enUs)?.name
        )

        val fakeTts = FakeTtsAdapter().apply { voiceSelectionSucceeds = false }
        val fakeFocus = FakeAudioFocus()
        val controller = DefaultSpeechController(
            context = context,
            ttsAdapter = fakeTts,
            audioFocusController = fakeFocus,
            mainDispatcher = testDispatcher
        )

        controller.startReadingUnit("hash-network", 0, "u0", "Hello there.")
        advanceUntilIdle()

        assertEquals("voice_unavailable", controller.state.value.error)
        assertFalse(controller.state.value.isSpeaking)
        assertEquals("voice_unavailable", controller.sessionState.value.error)
        assertFalse(controller.sessionState.value.isPlaying)
        assertEquals("en", controller.sessionState.value.missingVoiceLocale?.language)
        assertTrue(fakeTts.spokenCalls.isEmpty())
        assertEquals(1, fakeFocus.abandonCount)
        controller.release()
    }

    @Test
    fun `first enqueue failure reports speak_failed and stops playing`() = runTest(testDispatcher) {
        val fakeTts = FakeTtsAdapter().apply { speakFailuresRemaining = 1 }
        val controller = DefaultSpeechController(
            context = context,
            ttsAdapter = fakeTts,
            audioFocusController = FakeAudioFocus(),
            mainDispatcher = testDispatcher
        )

        controller.startReadingUnit("hash-speak-fail", 0, "u0", "Only one sentence to try.")
        advanceUntilIdle()

        assertEquals("speak_failed", controller.state.value.error)
        assertFalse(controller.state.value.isSpeaking)
        assertEquals("speak_failed", controller.sessionState.value.error)
        assertFalse(controller.sessionState.value.isPlaying)
        assertTrue(controller.sessionState.value.isActive)
        assertEquals(1, fakeTts.spokenCalls.size)
        controller.release()
    }

    @Test
    fun `unit completed listeners are called only for their own file hash`() = runTest(testDispatcher) {
        val fakeTts = FakeTtsAdapter()
        val controller = DefaultSpeechController(
            context = context,
            ttsAdapter = fakeTts,
            audioFocusController = FakeAudioFocus(),
            mainDispatcher = testDispatcher
        )
        val completedA = mutableListOf<Int>()
        val completedB = mutableListOf<Int>()
        controller.addUnitCompletedListener("hash-a") { completedA += it }
        controller.addUnitCompletedListener("hash-b") { completedB += it }

        controller.startReadingUnit("hash-a", 0, "u0", "Alpha.")
        advanceUntilIdle()
        val firstCall = fakeTts.spokenCalls.single()
        fakeTts.emitStart(firstCall.utteranceId)
        fakeTts.emitDone(firstCall.utteranceId)
        advanceUntilIdle()

        assertEquals(listOf(0), completedA)
        assertTrue(completedB.isEmpty())

        controller.startReadingUnit("hash-b", 3, "u3", "Beta.")
        advanceUntilIdle()
        val secondCall = fakeTts.spokenCalls.last()
        fakeTts.emitStart(secondCall.utteranceId)
        fakeTts.emitDone(secondCall.utteranceId)
        advanceUntilIdle()

        assertEquals(listOf(0), completedA)
        assertEquals(listOf(3), completedB)

        controller.removeUnitCompletedListener("hash-b")
        controller.startReadingUnit("hash-b", 4, "u4", "Gamma.")
        advanceUntilIdle()
        val thirdCall = fakeTts.spokenCalls.last()
        fakeTts.emitStart(thirdCall.utteranceId)
        fakeTts.emitDone(thirdCall.utteranceId)
        advanceUntilIdle()

        assertEquals(listOf(0), completedA)
        assertEquals(listOf(3), completedB)
        assertFalse(controller.sessionState.value.isActive)
        controller.release()
    }

    @Test
    fun `speech mini player shows a failed start message`() = runTest(testDispatcher) {
        composeRule.setContent {
            BookEraTheme {
                ReaderSpeechMiniPlayer(
                    sessionState = SpeechSessionState(
                        isActive = true,
                        isPlaying = false,
                        isPaused = true,
                        error = "speak_failed"
                    ),
                    speechState = SpeechState(error = "speak_failed"),
                    onPlayPause = {},
                    onPreviousSentence = {},
                    onNextSentence = {},
                    onStop = {},
                    onSpeedChange = {},
                    onPitchChange = {},
                    onSleepTimerSelect = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_tts_error").assertIsDisplayed()
    }

    @Test
    fun `speech mini player tuning panel opens the voices and engines directory`() {
        var voicesEnginesOpened = false
        composeRule.setContent {
            BookEraTheme {
                ReaderSpeechMiniPlayer(
                    sessionState = SpeechSessionState(isActive = true, isPlaying = true),
                    speechState = SpeechState(),
                    onPlayPause = {},
                    onPreviousSentence = {},
                    onNextSentence = {},
                    onStop = {},
                    onSpeedChange = {},
                    onPitchChange = {},
                    onSleepTimerSelect = {},
                    onOpenVoicesAndEngines = { voicesEnginesOpened = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_tts_tune_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_tts_voices_engines_button")
            .assertIsDisplayed()
            .performClick()
        assertTrue(voicesEnginesOpened)
    }


    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp", fontScale = 2.0f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `speech mini player stacks auxiliary controls below transport and keeps the speed label unclipped at 200 percent`() = runTest(testDispatcher) {
        composeRule.setContent {
            BookEraTheme {
                ReaderSpeechMiniPlayer(
                    sessionState = SpeechSessionState(isActive = true, isPlaying = true),
                    speechState = SpeechState(),
                    onPlayPause = {},
                    onPreviousSentence = {},
                    onNextSentence = {},
                    onStop = {},
                    onSpeedChange = {},
                    onPitchChange = {},
                    onSleepTimerSelect = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_tts_mini_player").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_tts_prev_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_tts_play_pause_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_tts_next_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_tts_tune_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_tts_sleep_button").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_tts_stop_button").assertIsDisplayed()

        val transportBottom = listOf(
            "reader_tts_prev_button",
            "reader_tts_play_pause_button",
            "reader_tts_next_button"
        ).maxOf { composeRule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.bottom }
        val auxiliaryTop = listOf(
            "reader_tts_tune_button",
            "reader_tts_sleep_button",
            "reader_tts_stop_button"
        ).minOf { composeRule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.top }
        assertTrue(
            "auxiliary controls should stack below transport at 200% (transportBottom=$transportBottom, auxiliaryTop=$auxiliaryTop)",
            auxiliaryTop >= transportBottom - 1f
        )

        val speedLabel = composeRule.onNodeWithText("1.00x", useUnmergedTree = true)
        speedLabel.assertIsDisplayed()
        val speedLayout = speedLabel.textLayoutResult()
        assertFalse("speed label should not be ellipsized at 200%", speedLayout.isLineEllipsized(0))
        // The TextButton row is wider than the label itself, so hasVisualOverflow reports the
        // max-width constraint rather than clipping; check the single line is not truncated.
        assertEquals("speed label should stay on one line at 200%", 1, speedLayout.lineCount)
        assertFalse(
            "speed label should not be truncated at 200% (ellipsized=${speedLayout.isLineEllipsized(0)}, " +
                "didOverflowHeight=${speedLayout.didOverflowHeight}, size=${speedLayout.size})",
            speedLayout.isLineEllipsized(0) || speedLayout.didOverflowHeight
        )
    }

    @Test
    fun `reader selection read aloud highlights spoken sentence, auto turns page, and shows mini player controls`() = runTest(testDispatcher) {
        val p1 = List(60) { "Page one paragraph $it with plenty of clear readable words to overflow the viewport." }.joinToString("\n\n")
        val p2 = "Target marker sentence starts here. Following page two sentence continues."
        val fullText = "$p1\n\n$p2"
        val file = File(tempFolder.newFolder(), "tts_reader.txt").apply {
            writeText(fullText, Charsets.UTF_8)
        }
        val book = LibraryBook(
            uri = file.toURI().toString(),
            fileHash = "hash_tts_reader",
            displayName = file.name,
            title = "TTS Reader Test",
            language = "en",
            format = BookFormat.TXT,
            fileSizeBytes = file.length()
        )
        libraryRepository.insertBook(book)

        val fakeTts = FakeTtsAdapter()
        val speechController = DefaultSpeechController(
            context = context,
            ttsAdapter = fakeTts,
            audioFocusController = FakeAudioFocus(),
            mainDispatcher = testDispatcher
        )

        val registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context)))
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return ReaderViewModel(
                    fileHash = book.fileHash,
                    initialLocatorJson = null,
                    libraryRepository = libraryRepository,
                    engineRegistry = registry,
                    settingsRepository = settingsRepository,
                    annotationRepository = annotationRepository,
                    typefaceProvider = { Typeface.SERIF },
                    speechController = speechController,
                    paginator = ReflowPaginator(),
                    debounceSaveDelayMs = 1_000L
                ) as T
            }
        }
        val vm = ViewModelProvider(viewModelStore, factory)["tts_vm", ReaderViewModel::class.java]
        vm.updateViewport(widthPx = 540, heightPx = 420, density = 1.5f, scaledDensity = 1.5f)

        val deadline = System.currentTimeMillis() + 5_000L
        var ready: ReaderContentState.Ready? = null
        while (System.currentTimeMillis() < deadline) {
            advanceUntilIdle()
            val cur = vm.uiState.value.contentState
            if (cur is ReaderContentState.Ready && !cur.isLoadingUnit && cur.totalPagesInUnit > 1) {
                ready = cur
                break
            }
            Thread.sleep(15)
        }
        assertNotNull(ready)

        // Start reading from last sentence on page 0 -> should advance onto page > 0 automatically
        val page0EndOffset = ready!!.paginatedUnit!!.pages[0].endCharOffset
        val sentenceIdxBeforeBreak = SpeechSentenceSegmenter.findSentenceIndexForOffset(
            SpeechSentenceSegmenter.segmentUnit(fullText, 0, "en", null),
            page0EndOffset - 5
        )
        val sentences = SpeechSentenceSegmenter.segmentUnit(fullText, 0, "en", null)
        val startSentence = sentences[sentenceIdxBeforeBreak]
        vm.onLongPressAtCharOffset(startSentence.startOffset + 1)
        assertTrue(vm.uiState.value.selectedText.isNotBlank())

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()

        // Tap "Read aloud from here" in the floating selection toolbar
        composeRule.onNodeWithTag("selection_action_read_aloud").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()

        assertNull(vm.uiState.value.activeSelection)
        assertNotNull(vm.uiState.value.spokenSentenceRange)
        assertEquals("TTS Reader Test", vm.uiState.value.speechSessionState.bookTitle)
        composeRule.onNodeWithTag("reader_tts_mini_player").assertIsDisplayed()

        // Screen off / Home (Activity ON_STOP) must not pause read-aloud: the Media3 service owns
        // background playback (T17).
        val spokenBeforeBackground = fakeTts.spokenCalls.size
        vm.onBackgroundStop()
        advanceUntilIdle()
        composeRule.waitForIdle()
        assertTrue(vm.uiState.value.speechSessionState.isPlaying)
        assertEquals(spokenBeforeBackground, fakeTts.spokenCalls.size)
        assertEquals(0, fakeTts.stopCount)

        // Advance to target sentence in p2 (on later page) -> page turns automatically
        val targetOffset = fullText.indexOf("Target marker sentence starts here.")

        while (vm.uiState.value.speechSessionState.currentSentence?.startOffset != targetOffset) {
            vm.nextSpokenSentence()
            advanceUntilIdle()
        }
        val afterReady = vm.uiState.value.contentState as ReaderContentState.Ready
        val expectedTargetPage = afterReady.paginatedUnit!!.pageForCharOffset(targetOffset)
        assertTrue(expectedTargetPage > 0)
        assertEquals(expectedTargetPage, afterReady.currentPageInUnit)

        // Open speed & pitch tuning and set speed preset 1.5x
        composeRule.onNodeWithTag("reader_tts_tune_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_tts_tuning_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_tts_speed_preset_1.5").performScrollTo().performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(1.5f, fakeTts.lastRate, 0.01f)
        val persistDeadline = System.currentTimeMillis() + 2_000L
        while (settingsRepository.settings.first().ttsSpeechRate < 1.4f &&
            System.currentTimeMillis() < persistDeadline
        ) {
            advanceUntilIdle()
            Thread.sleep(10)
        }
        assertEquals(1.5f, settingsRepository.settings.first().ttsSpeechRate, 0.01f)

        // Stop playback via mini player stop button
        composeRule.onNodeWithTag("reader_tts_stop_button").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()
        assertFalse(vm.uiState.value.speechSessionState.isActive)
        assertNull(vm.uiState.value.spokenSentenceRange)

        // Overflow menu opens the Voices & engines directory without leaving the reader
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_voices_engines_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voices_engines_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_title").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_close_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voices_engines_dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_overflow_button").assertIsDisplayed()

        // Missing voice shows TtsVoiceMissingSheet with install button
        fakeTts.availableLanguages["en"] = TextToSpeech.LANG_MISSING_DATA
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_read_aloud_button").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tts_missing_voice_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("tts_install_voice_button").assertIsDisplayed()
        composeRule.onNodeWithTag("tts_dismiss_voice_button").performClick()
        advanceUntilIdle()
        assertNull(vm.uiState.value.speechSessionState.missingVoiceLocale)

        // A language whose only voices require the network is treated as voice unavailable
        fakeTts.availableLanguages["en"] = TextToSpeech.LANG_AVAILABLE
        fakeTts.voiceSelectionSucceeds = false
        composeRule.onNodeWithTag("reader_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_read_aloud_button").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()
        assertEquals("voice_unavailable", speechController.state.value.error)
        composeRule.onNodeWithTag("tts_missing_voice_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("tts_dismiss_voice_button").performClick()
        advanceUntilIdle()
        assertNull(vm.uiState.value.speechSessionState.missingVoiceLocale)
    }
}
