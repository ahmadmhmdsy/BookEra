package app.bookera.data.speech

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri

/**
 * User-tapped intents for the Voices & engines directory. BookEra only opens
 * system settings or a web page here; it never downloads or installs an engine
 * itself and declares no INTERNET permission.
 */
object TtsSettingsLauncher {
    const val ACTION_SYSTEM_TTS_SETTINGS = "com.android.settings.TTS_SETTINGS"

    fun createSystemTtsSettingsIntent(): Intent =
        Intent(ACTION_SYSTEM_TTS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createFallbackSystemTtsSettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Android matches link schemes case-sensitively, so "HTTPS:" is made lowercase first. */
    fun createExternalLinkIntent(url: String): Intent =
        Intent(Intent.ACTION_VIEW, url.toUri().normalizeScheme()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun launchSystemTtsSettings(context: Context): Boolean {
        val candidates = listOf(
            createSystemTtsSettingsIntent(),
            createFallbackSystemTtsSettingsIntent()
        )
        return candidates.any { intent ->
            runCatching { context.startActivity(intent) }.isSuccess
        }
    }

    fun launchExternalLink(context: Context, url: String): Boolean =
        runCatching { context.startActivity(createExternalLinkIntent(url)) }.isSuccess
}
