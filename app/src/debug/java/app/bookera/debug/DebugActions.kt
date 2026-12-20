package app.bookera.debug

import android.content.Context
import androidx.core.content.ContextCompat
import app.bookera.data.speech.DebugMediaPlaybackService

fun startDebugPlaybackService(context: Context): Boolean {
    ContextCompat.startForegroundService(context, DebugMediaPlaybackService.startIntent(context))
    return true
}
