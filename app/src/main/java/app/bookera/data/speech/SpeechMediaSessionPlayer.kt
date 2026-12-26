package app.bookera.data.speech

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Owns the partial wake lock that keeps the CPU (and TTS) alive while the screen is off. */
interface PlaybackWakeLock {
    fun setPlaying(playing: Boolean)
    fun release()
}

class SpeechPlaybackWakeLock(context: Context) : PlaybackWakeLock {

    private val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val lock: PowerManager.WakeLock? = powerManager?.newWakeLock(
        PowerManager.PARTIAL_WAKE_LOCK,
        WAKE_LOCK_TAG
    )?.apply { setReferenceCounted(false) }

    private var held = false

    @SuppressLint("WakelockTimeout")
    override fun setPlaying(playing: Boolean) {
        val wakeLock = lock ?: return
        if (playing && !held) {
            // Held only while speech is playing; pause/stop/release always clear it. Read-aloud can
            // legitimately run for hours with the screen off, so there is no fixed timeout.
            runCatching { wakeLock.acquire() }
                .onSuccess { held = true }
                .onFailure { Log.w(TAG, "Unable to acquire read-aloud wake lock", it) }
        } else if (!playing && held) {
            release()
        }
    }

    override fun release() {
        if (!held) return
        held = false
        runCatching { lock?.release() }
    }

    private companion object {
        const val WAKE_LOCK_TAG = "BookEra:readAloud"
        const val TAG = "SpeechPlaybackWakeLock"
    }
}

/**
 * Media3 player that turns [DefaultSpeechController]'s sentence playback into a real player, so
 * Media3 can show the read-aloud notification/lock-screen controls and keep the session alive
 * with the screen off.
 *
 * The engine remains the source of truth for speech (audio focus, voices, sleep timer); this class
 * only mirrors its state and forwards transport controls. It deliberately does not request audio
 * focus: the controller's own focus request governs interruption and ducking.
 */
@OptIn(UnstableApi::class)
class SpeechMediaSessionPlayer(
    context: Context,
    private val controller: DefaultSpeechController,
    private val fallbackTitle: String,
    private val wakeLock: PlaybackWakeLock = SpeechPlaybackWakeLock(context)
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var released = false
    private var lastKey: PlaybackKey = keyOf(controller.sessionState.value)

    init {
        // Bring the wake lock in line with an already-playing session (e.g. media button start).
        wakeLock.setPlaying(controller.sessionState.value.isActive && controller.sessionState.value.isPlaying)
        scope.launch {
            controller.sessionState.collect { state ->
                if (released) return@collect
                wakeLock.setPlaying(state.isActive && state.isPlaying)
                val key = keyOf(state)
                if (key != lastKey) {
                    lastKey = key
                    invalidateState()
                }
            }
        }
    }

    override fun getState(): State {
        val session = controller.sessionState.value
        val rate = session.speechRate.coerceIn(0.5f, 2.0f)
        val builder = State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlaybackParameters(PlaybackParameters(rate, 1f))
            .setAudioAttributes(AUDIO_ATTRIBUTES)
            .setIsLoading(false)

        val playlist = playlistFor(session)
        if (!session.isActive || playlist.isEmpty()) {
            return builder
                .setPlaybackState(Player.STATE_IDLE)
                .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaylist(emptyList())
                .build()
        }

        val currentIndex = session.currentSentenceIndex.coerceIn(0, playlist.lastIndex)
        return builder
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(session.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(currentIndex)
            // Sentences are not seekable; only the current sentence position is meaningful.
            .setContentPositionMs(0L)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            controller.resume()
        } else {
            controller.pause()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        controller.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        if (!released) {
            released = true
            scope.cancel()
            wakeLock.release()
            if (controller.sessionState.value.isActive) {
                controller.stop()
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> controller.next()
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> controller.previous()
        }
        return Futures.immediateVoidFuture()
    }

    private fun playlistFor(session: SpeechSessionState): List<MediaItemData> {
        if (!session.isActive || session.sentences.isEmpty()) return emptyList()
        val title = session.bookTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val chapter = session.unitTitle?.takeIf { it.isNotBlank() && it != title }
        return session.sentences.map { sentence ->
            val uid = "${session.fileHash.orEmpty()}:${session.unitIndex}:${sentence.index}:${sentence.startOffset}"
            val metadata = MediaMetadata.Builder()
                .setTitle(title)
                .apply { if (chapter != null) setArtist(chapter) }
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build()
            val mediaItem = MediaItem.Builder()
                .setMediaId(uid)
                .setMediaMetadata(metadata)
                .build()
            MediaItemData.Builder(uid)
                .setMediaItem(mediaItem)
                .setMediaMetadata(metadata)
                // A spoken sentence has no known duration and no seekable position. Marking it
                // dynamic also suppresses Media3's elapsed-time chronometer, which would reset on
                // every play/pause or chapter change because the content position is always 0.
                .setIsDynamic(true)
                .build()
        }
    }

    private fun keyOf(state: SpeechSessionState): PlaybackKey = PlaybackKey(
        isActive = state.isActive,
        isPlaying = state.isPlaying,
        fileHash = state.fileHash,
        unitIndex = state.unitIndex,
        currentSentenceIndex = state.currentSentenceIndex,
        speechRate = state.speechRate,
        bookTitle = state.bookTitle,
        unitTitle = state.unitTitle,
        sentences = state.sentences
    )

    private data class PlaybackKey(
        val isActive: Boolean,
        val isPlaying: Boolean,
        val fileHash: String?,
        val unitIndex: Int,
        val currentSentenceIndex: Int,
        val speechRate: Float,
        val bookTitle: String?,
        val unitTitle: String?,
        val sentences: List<SpokenSentence>
    )

    private companion object {
        val COMMANDS: Player.Commands = Player.Commands.Builder()
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_STOP)
            .add(Player.COMMAND_RELEASE)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_GET_TIMELINE)
            .add(Player.COMMAND_GET_METADATA)
            .add(Player.COMMAND_GET_AUDIO_ATTRIBUTES)
            .add(Player.COMMAND_GET_TRACKS)
            .add(Player.COMMAND_GET_VOLUME)
            .build()

        val AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
    }
}
