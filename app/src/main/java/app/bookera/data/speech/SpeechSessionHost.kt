package app.bookera.data.speech

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Brings up the background read-aloud session when playback begins.
 *
 * Kept as a one-method seam so [DefaultSpeechController] stays testable without a running
 * service (the default is no host) and so the service can be swapped without touching the
 * controller's playback logic.
 */
fun interface SpeechSessionHost {
    fun ensureSessionStarted()
}

/**
 * Starts [SpeechMediaSessionService] from the foreground reader. [DefaultSpeechController] calls
 * this whenever playback (re)starts; once the service is up it keeps itself alive for the whole
 * engine session, so the host skips redundant starts.
 *
 * Every startService schedules an onStartCommand that must run on the main thread within the
 * foreground-service timeout. Asking again while the service is already up buys nothing and, on a
 * starved device, can end in an "executing service" ANR; while the service is tearing down we do
 * ask again so a quick Stop then Read aloud does not lose the fresh session.
 */
class SpeechMediaSessionHost(
    context: Context,
    private val isServiceActive: () -> Boolean = {
        SpeechMediaSessionService.isRunning && !SpeechMediaSessionService.isShuttingDown
    }
) : SpeechSessionHost {

    private val appContext = context.applicationContext

    override fun ensureSessionStarted() {
        if (isServiceActive()) return
        runCatching {
            appContext.startService(Intent(appContext, SpeechMediaSessionService::class.java))
        }.onFailure { error ->
            Log.w(TAG, "Unable to start the read-aloud media service", error)
        }
    }

    private companion object {
        const val TAG = "SpeechSessionHost"
    }
}
