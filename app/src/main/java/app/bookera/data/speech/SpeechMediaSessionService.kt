package app.bookera.data.speech

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.bookera.BookEraApplication
import app.bookera.MainActivity
import app.bookera.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Hosts the read-aloud [MediaSession] so speech keeps going with the screen off.
 *
 * [DefaultSpeechController] owns the TTS engine, audio focus and session state; this service only
 * gives that session a Media3 player, notification, lock-screen/Bluetooth controls and a
 * foreground-service lifetime. It starts when the reader starts speaking (via
 * [SpeechMediaSessionHost]) and stops itself as soon as the engine session ends.
 */
@OptIn(UnstableApi::class)
class SpeechMediaSessionService : MediaSessionService() {

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "bookera_read_aloud"
        const val NOTIFICATION_ID = 4301

        /** Process-local guard so the reader does not start the service again while it is up. */
        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * True while this service is tearing down. A new start is allowed during that window so a
         * quick Stop then Read aloud does not lose the fresh session.
         */
        @Volatile
        var isShuttingDown: Boolean = false
            private set

        private const val TAG = "SpeechMediaSessionSvc"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var stateJob: Job? = null
    private var controller: DefaultSpeechController? = null
    private var mediaSession: MediaSession? = null
    private var player: SpeechMediaSessionPlayer? = null
    private var shuttingDown = false

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        isShuttingDown = false
        controller = ((application as? BookEraApplication)?.container?.speechController) as? DefaultSpeechController
        val provider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.read_aloud_notification_channel)
            .setNotificationId(NOTIFICATION_ID)
            .build()
            .apply { setSmallIcon(R.drawable.ic_notification_read_aloud) }
        setMediaNotificationProvider(provider)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val speech = controller
        if (speech != null && speech.sessionState.value.isActive) {
            shuttingDown = false
            isShuttingDown = false
            ensureSession()
            observeSpeechSession(speech)
        } else if (mediaSession != null || player != null) {
            stopSessionAndSelf()
        } else {
            // Started by a stale notification/media button after the engine session ended: the
            // base class already handled any foreground-service requirement (stopSelfSafely).
            stopSelf(startId)
        }
        // A dead process has no TTS state to restore, so there is nothing useful to restart.
        return START_NOT_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        val speech = controller ?: return null
        if (!speech.sessionState.value.isActive) return null
        shuttingDown = false
        observeSpeechSession(speech)
        return ensureSession()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep reading when the task is dismissed mid-playback; the speech engine and wake lock
        // keep running in the foreground service. If paused or stopped, clean everything up.
        if (controller?.sessionState?.value?.isPlaying == true) return
        runCatching { controller?.stop() }
        stopSessionAndSelf()
    }

    override fun onDestroy() {
        shuttingDown = true
        isShuttingDown = true
        stateJob?.cancel()
        stateJob = null
        val speech = controller
        if (speech?.sessionState?.value?.isActive == true) {
            runCatching { speech.stop() }
        }
        releaseSessionAndPlayer()
        serviceScope.cancel()
        controller = null
        isRunning = false
        isShuttingDown = false
        super.onDestroy()
    }

    private fun ensureSession(): MediaSession? {
        mediaSession?.let { return it }
        val speech = controller ?: return null
        val speechPlayer = SpeechMediaSessionPlayer(
            context = this,
            controller = speech,
            fallbackTitle = getString(R.string.app_name)
        )
        val session = MediaSession.Builder(this, speechPlayer)
            .setSessionActivity(openAppPendingIntent())
            .build()
        player = speechPlayer
        mediaSession = session
        // The session must be added explicitly: no controller may ever connect when read-aloud is
        // started from the reader, and Media3 only shows the notification for added sessions.
        addSession(session)
        return session
    }

    private fun observeSpeechSession(speech: DefaultSpeechController) {
        if (stateJob != null) return
        stateJob = serviceScope.launch {
            speech.sessionState.collect { state ->
                if (!state.isActive && !shuttingDown) {
                    stopSessionAndSelf()
                }
            }
        }
    }

    private fun stopSessionAndSelf() {
        if (shuttingDown) return
        shuttingDown = true
        isShuttingDown = true
        stateJob?.cancel()
        stateJob = null
        releaseSessionAndPlayer()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun releaseSessionAndPlayer() {
        val session = mediaSession
        mediaSession = null
        val speechPlayer = player
        player = null
        if (session != null) {
            runCatching { session.release() }
                .onFailure { Log.w(TAG, "Failed to release read-aloud media session", it) }
        }
        if (speechPlayer != null) {
            runCatching { speechPlayer.release() }
                .onFailure { Log.w(TAG, "Failed to release read-aloud player", it) }
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
