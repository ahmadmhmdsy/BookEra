package app.bookera.data.speech

import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TtsCatalogTest {

    @Test
    fun `grouping puts Arabic voices first and separates local from network voices`() {
        val voices = listOf(
            TtsVoiceSummary("Arabic network", "ar-SA", true),
            TtsVoiceSummary("English local", "en-US", false),
            TtsVoiceSummary("Arabic local", "ar-EG", false),
            TtsVoiceSummary("French network", "fr-FR", true),
            TtsVoiceSummary("Unknown language", "", false)
        )

        val groups = groupTtsVoices(voices)

        assertEquals(listOf("Arabic local", "Arabic network"), groups.arabicVoices.map { it.name })
        assertEquals(listOf("Unknown language", "English local"), groups.otherLocalVoices.map { it.name })
        assertEquals(listOf("French network"), groups.otherNetworkVoices.map { it.name })
        assertEquals(5, groups.totalCount)
        assertEquals(3, groups.localCount)
        assertEquals(2, groups.networkCount)
        assertEquals(1, groups.arabicVoices.count { !it.networkRequired })
    }

    @Test
    fun `Arabic detection accepts common Arabic language tag forms`() {
        assertTrue(TtsVoiceSummary("a", "ar", false).isArabic)
        assertTrue(TtsVoiceSummary("a", "ar-EG", false).isArabic)
        assertTrue(TtsVoiceSummary("a", "ar_SA", false).isArabic)
        assertTrue(TtsVoiceSummary("a", "AR", false).isArabic)
        assertFalse(TtsVoiceSummary("a", "en-US", false).isArabic)
        assertFalse(TtsVoiceSummary("a", "ara", false).isArabic)
        assertFalse(TtsVoiceSummary("a", "", false).isArabic)
    }

    @Test
    fun `empty voices produce empty groups`() {
        val groups = groupTtsVoices(emptyList())
        assertTrue(groups.arabicVoices.isEmpty())
        assertTrue(groups.otherLocalVoices.isEmpty())
        assertTrue(groups.otherNetworkVoices.isEmpty())
        assertEquals(0, groups.totalCount)
        assertEquals(0, groups.localCount)
        assertEquals(0, groups.networkCount)
    }

    @Test
    fun `launcher builds user-tapped system settings, fallback, and link intents`() {
        val ttsSettings = TtsSettingsLauncher.createSystemTtsSettingsIntent()
        assertEquals("com.android.settings.TTS_SETTINGS", ttsSettings.action)
        assertTrue((ttsSettings.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val fallback = TtsSettingsLauncher.createFallbackSystemTtsSettingsIntent()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, fallback.action)
        assertTrue((fallback.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val link = TtsSettingsLauncher.createExternalLinkIntent(
            "https://f-droid.org/packages/com.reecedunn.espeak/"
        )
        assertEquals(Intent.ACTION_VIEW, link.action)
        assertEquals("https://f-droid.org/packages/com.reecedunn.espeak/", link.dataString)
        assertTrue((link.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertEquals(
            "https://Example.org/A",
            TtsSettingsLauncher.createExternalLinkIntent("HTTPS://Example.org/A").dataString
        )
    }

    @Test
    fun `inspector does nothing after it has been shut down`() {
        val inspector = TtsCatalogInspector(ApplicationProvider.getApplicationContext())
        var callbackCalled = false
        inspector.shutdown()
        inspector.inspect(
            onResult = { callbackCalled = true },
            onError = { callbackCalled = true }
        )
        assertFalse(callbackCalled)
    }
}
