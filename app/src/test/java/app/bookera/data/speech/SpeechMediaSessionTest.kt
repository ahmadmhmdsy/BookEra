package app.bookera.data.speech

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.speech.tts.TextToSpeech
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@androidx.annotation.OptIn(UnstableApi::class)
class SpeechMediaSessionTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var application: Application

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeTtsAdapter : TtsEngineAdapter {
        data class SpokenCall(val text: String, val queueMode: Int, val utteranceId: String, val lang: String?)

        private var listener: TtsEngineListener? = null
        val spokenCalls = mutableListOf<SpokenCall>()
        var currentLocale: Locale = Locale.ENGLISH
        var lastRate: Float = 1.0f
        var lastPitch: Float = 1.0f
        var stopCount: Int = 0

        override fun initialize(onReady: (Boolean) -> Unit) = onReady(true)

        override fun setListener(listener: TtsEngineListener) {
            this.listener = listener
        }

        override fun isLanguageAvailable(locale: Locale): Int =
            if (locale.language == "ar" || locale.language == "en") TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED

        override fun selectVoiceForLocale(locale: Locale): Boolean {
            currentLocale = locale
            return true
        }

        override fun setSpeechRate(rate: Float) {
            lastRate = rate
        }

        override fun setPitch(pitch: Float) {
            lastPitch = pitch
        }

        override fun speak(text: String, queueMode: Int, utteranceId: String): Int {
            spokenCalls.add(SpokenCall(text, queueMode, utteranceId, currentLocale.language))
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

        override fun requestFocus(onFocusLost: () -> Unit): Boolean {
            requestCount++
            return true
        }

        override fun abandonFocus() {
            abandonCount++
        }
    }

    private class FakeWakeLock : PlaybackWakeLock {
        var held = false
        var releaseCalls = 0

        override fun setPlaying(playing: Boolean) {
            held = playing
        }

        override fun release() {
            held = false
            releaseCalls++
        }
    }

    private class RecordingSessionHost : SpeechSessionHost {
        var starts = 0
        override fun ensureSessionStarted() {
            starts++
        }
    }

    private fun controller(
        tts: FakeTtsAdapter = FakeTtsAdapter(),
        focus: FakeAudioFocus = FakeAudioFocus(),
        host: SpeechSessionHost? = RecordingSessionHost()
    ): DefaultSpeechController = DefaultSpeechController(
        context = application,
        ttsAdapter = tts,
        audioFocusController = focus,
        mainDispatcher = testDispatcher,
        sessionHost = host
    )

    private fun startUnit(
        controller: DefaultSpeechController,
        fileHash: String = "book-hash",
        unitIndex: Int = 0,
        unitTitle: String = "Chapter One",
        text: String = "First sentence. Second sentence. Third sentence.",
        withTitles: Boolean = true
    ) {
        controller.startReadingUnit(
            fileHash = fileHash,
            unitIndex = unitIndex,
            unitHref = "unit_$unitIndex",
            unitText = text,
            bookLanguage = "en",
            unitLanguage = "en",
            bookTitle = if (withTitles) "My Book" else null,
            unitTitle = if (withTitles) unitTitle else null
        )
    }

    @Test
    fun `active session is mirrored as a ready playlist with book and chapter metadata`() = runTest(testDispatcher) {
        val tts = FakeTtsAdapter()
        val host = RecordingSessionHost()
        val speech = controller(tts = tts, host = host)
        startUnit(speech)
        advanceUntilIdle()
        assertEquals(1, host.starts)

        val wakeLock = FakeWakeLock()
        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", wakeLock)
        advanceUntilIdle()

        assertEquals(Player.STATE_READY, player.playbackState)
        assertTrue(player.playWhenReady)
        assertEquals(3, player.mediaItemCount)
        assertEquals(0, player.currentMediaItemIndex)
        assertEquals("My Book", player.mediaMetadata.title?.toString())
        assertEquals("Chapter One", player.mediaMetadata.artist?.toString())
        assertEquals("My Book", player.getMediaItemAt(1).mediaMetadata.title?.toString())
        assertEquals("My Book", player.getMediaItemAt(2).mediaMetadata.title?.toString())
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        assertEquals(3, ids.toSet().size)
        assertTrue(ids.all { it.contains("book-hash:0:") })
        assertTrue(player.availableCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(player.availableCommands.contains(Player.COMMAND_STOP))
        assertTrue(player.availableCommands.contains(Player.COMMAND_RELEASE))
        assertTrue(player.availableCommands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(player.availableCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
        assertFalse(player.availableCommands.contains(Player.COMMAND_SEEK_TO_MEDIA_ITEM))
        assertFalse(player.availableCommands.contains(Player.COMMAND_PREPARE))
        assertEquals(1f, player.playbackParameters.speed, 0.001f)
        assertEquals(androidx.media3.common.C.USAGE_MEDIA, player.audioAttributes.usage)
        assertEquals(androidx.media3.common.C.AUDIO_CONTENT_TYPE_SPEECH, player.audioAttributes.contentType)
        assertTrue("wakelock should be held while speaking", wakeLock.held)
        player.release()
        advanceUntilIdle()
    }

    @Test
    fun `missing titles fall back to the app name and drop an empty chapter line`() = runTest(testDispatcher) {
        val speech = controller()
        startUnit(speech, withTitles = false)
        advanceUntilIdle()

        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", FakeWakeLock())
        advanceUntilIdle()

        assertEquals("BookEra", player.mediaMetadata.title?.toString())
        assertNull(player.mediaMetadata.artist)
        player.release()
        advanceUntilIdle()
    }

    @Test
    fun `play pause and stop map to the speech engine and wake lock`() = runTest(testDispatcher) {
        val tts = FakeTtsAdapter()
        val host = RecordingSessionHost()
        val speech = controller(tts = tts, host = host)
        val wakeLock = FakeWakeLock()
        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", wakeLock)
        advanceUntilIdle()
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertFalse(wakeLock.held)

        startUnit(speech)
        advanceUntilIdle()
        assertEquals(1, host.starts)
        assertEquals(Player.STATE_READY, player.playbackState)
        assertTrue(player.playWhenReady)
        assertTrue(wakeLock.held)

        player.pause()
        advanceUntilIdle()
        assertFalse(speech.sessionState.value.isPlaying)
        assertTrue(speech.sessionState.value.isPaused)
        assertFalse(player.playWhenReady)
        assertEquals(Player.STATE_READY, player.playbackState)
        assertFalse("wakelock must be released when paused", wakeLock.held)

        player.play()
        advanceUntilIdle()
        assertTrue(speech.sessionState.value.isPlaying)
        assertTrue(player.playWhenReady)
        assertTrue(wakeLock.held)
        assertEquals(2, host.starts)

        player.stop()
        advanceUntilIdle()
        assertFalse(speech.sessionState.value.isActive)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertEquals(0, player.mediaItemCount)
        assertFalse(player.playWhenReady)
        assertFalse(wakeLock.held)
        player.release()
        advanceUntilIdle()
    }

    @Test
    fun `next and previous move between spoken sentences`() = runTest(testDispatcher) {
        val speech = controller()
        startUnit(speech)
        advanceUntilIdle()
        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", FakeWakeLock())
        advanceUntilIdle()

        player.seekToNextMediaItem()
        advanceUntilIdle()
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(1, speech.sessionState.value.currentSentenceIndex)

        player.seekToNext()
        advanceUntilIdle()
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(2, speech.sessionState.value.currentSentenceIndex)

        player.seekToPreviousMediaItem()
        advanceUntilIdle()
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(1, speech.sessionState.value.currentSentenceIndex)

        player.seekToPrevious()
        advanceUntilIdle()
        assertEquals(0, player.currentMediaItemIndex)
        assertEquals(0, speech.sessionState.value.currentSentenceIndex)

        // A direct arbitrary seek is not advertised, so it must not move the reader.
        player.seekTo(2, 0L)
        advanceUntilIdle()
        assertEquals(0, player.currentMediaItemIndex)
        player.release()
        advanceUntilIdle()
    }

    @Test
    fun `automatic sentence advance from TTS updates the player`() = runTest(testDispatcher) {
        val tts = FakeTtsAdapter()
        val speech = controller(tts = tts)
        startUnit(speech)
        advanceUntilIdle()
        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", FakeWakeLock())
        advanceUntilIdle()
        assertEquals(0, player.currentMediaItemIndex)

        val firstUtterance = tts.spokenCalls.first().utteranceId
        tts.emitStart(firstUtterance)
        advanceUntilIdle()
        val secondUtterance = tts.spokenCalls[1].utteranceId
        tts.emitDone(firstUtterance)
        advanceUntilIdle()

        // The highlighted sentence moves when the next utterance starts, not when the previous
        // one finishes, so the highlight always matches the audio being spoken.
        assertEquals(0, speech.sessionState.value.currentSentenceIndex)
        assertEquals(0, player.currentMediaItemIndex)

        tts.emitStart(secondUtterance)
        advanceUntilIdle()
        assertEquals(1, speech.sessionState.value.currentSentenceIndex)
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(Player.STATE_READY, player.playbackState)
        assertTrue(player.playWhenReady)
        player.release()
        advanceUntilIdle()
    }

    @Test
    fun `next on the last sentence asks the reader for the next chapter and follows it`() = runTest(testDispatcher) {
        val host = RecordingSessionHost()
        val speech = controller(host = host)
        val completedUnits = mutableListOf<Int>()
        speech.addUnitCompletedListener("book-hash") { completedUnits.add(it) }
        startUnit(speech, unitIndex = 0, unitTitle = "Chapter One")
        advanceUntilIdle()
        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", FakeWakeLock())
        advanceUntilIdle()
        player.seekToNextMediaItem()
        player.seekToNextMediaItem()
        advanceUntilIdle()
        assertEquals(2, player.currentMediaItemIndex)

        // The notification's next button uses seekToNextMediaItem(), which is a no-op at the last
        // item unless handled. It must still ask for the next unit.
        player.seekToNextMediaItem()
        advanceUntilIdle()
        assertEquals(listOf(0), completedUnits)
        assertTrue(speech.sessionState.value.isActive)

        // The reader bridge responds by starting the next unit on the same engine session.
        startUnit(
            speech,
            unitIndex = 1,
            unitTitle = "Chapter Two",
            text = "Next chapter starts here. It keeps going."
        )
        advanceUntilIdle()
        assertEquals(2, player.mediaItemCount)
        assertEquals(0, player.currentMediaItemIndex)
        assertEquals("My Book", player.mediaMetadata.title?.toString())
        assertEquals("Chapter Two", player.mediaMetadata.artist?.toString())
        assertEquals(4, host.starts)
        player.release()
        advanceUntilIdle()
    }

    @Test
    fun `speech rate changes reach the player state`() = runTest(testDispatcher) {
        val speech = controller()
        startUnit(speech)
        advanceUntilIdle()
        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", FakeWakeLock())
        advanceUntilIdle()
        assertEquals(1f, player.playbackParameters.speed, 0.001f)

        speech.setSpeechRate(1.5f)
        advanceUntilIdle()
        assertEquals(1.5f, player.playbackParameters.speed, 0.001f)
        player.release()
        advanceUntilIdle()
    }

    @Test
    fun `releasing the player while speaking stops the engine and clears the wake lock`() = runTest(testDispatcher) {
        val speech = controller()
        startUnit(speech)
        advanceUntilIdle()
        val wakeLock = FakeWakeLock()
        val player = SpeechMediaSessionPlayer(application, speech, "BookEra", wakeLock)
        advanceUntilIdle()
        assertTrue(wakeLock.held)

        player.release()
        advanceUntilIdle()
        assertFalse(wakeLock.held)
        assertEquals(1, wakeLock.releaseCalls)
        assertFalse(speech.sessionState.value.isActive)
    }

    @Test
    fun `session host starts the production media service`() {
        assertFalse(SpeechMediaSessionService.isRunning)
        val host = SpeechMediaSessionHost(application)
        host.ensureSessionStarted()

        val started = shadowOf(application).nextStartedService
        assertNotNull(started)
        assertEquals(
            SpeechMediaSessionService::class.java.name,
            started.component?.className
        )
    }

    @Test
    fun `session host starts only when the media service is not already active`() {
        SpeechMediaSessionHost(application) { true }.ensureSessionStarted()
        assertNull(shadowOf(application).nextStartedService)

        SpeechMediaSessionHost(application) { false }.ensureSessionStarted()
        val started = shadowOf(application).nextStartedService
        assertNotNull(started)
        assertEquals(
            SpeechMediaSessionService::class.java.name,
            started.component?.className
        )
    }

    @Test
    fun `manifest declares the media playback service, its intent filter and permissions`() {
        val serviceInfo = application.packageManager.getServiceInfo(
            ComponentName(application, SpeechMediaSessionService::class.java),
            0
        )
        assertTrue(serviceInfo.exported)
        assertTrue(
            "foregroundServiceType must include mediaPlayback",
            (serviceInfo.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) != 0
        )

        val resolved = application.packageManager.queryIntentServices(
            Intent("androidx.media3.session.MediaSessionService").setPackage(application.packageName),
            0
        )
        assertTrue(
            "MediaSessionService action must resolve to SpeechMediaSessionService",
            resolved.any { it.serviceInfo.name == SpeechMediaSessionService::class.java.name }
        )

        @Suppress("DEPRECATION")
        val packageInfo = application.packageManager.getPackageInfo(
            application.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requested = packageInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(requested.contains(android.Manifest.permission.WAKE_LOCK))
        assertTrue(requested.contains(android.Manifest.permission.FOREGROUND_SERVICE))
        assertTrue(requested.contains("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"))
    }
}
