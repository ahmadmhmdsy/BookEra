package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.domain.model.AppLanguage
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ShellThemePreset
import app.bookera.ui.theme.ClassicTealWarmPaperTokens
import app.bookera.ui.theme.toTokens
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name and localized strings exist in English and Arabic`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("BookEra", context.getString(R.string.app_name))

        val arabicConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("ar"))
        }
        val arabicContext = context.createConfigurationContext(arabicConfig)
        assertEquals("المكتبة", arabicContext.getString(R.string.drawer_library))
        assertEquals("الإعدادات", arabicContext.getString(R.string.drawer_settings))
    }

    @Test
    fun `theme tokens and reader modes match design spec`() {
        assertEquals(Color(0xFF00695C), ClassicTealWarmPaperTokens.topBarContainer)
        assertEquals(Color(0xFFFAF8F3), ClassicTealWarmPaperTokens.background)
        assertEquals(ReaderColorMode.entries.size, 5)
        assertEquals(ShellThemePreset.entries.size, 3)
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromTag("ar-EG"))
        ReaderColorMode.entries.forEach { mode ->
            mode.toTokens()
        }
    }

    @Test
    fun `contracts and registry instantiate cleanly`() {
        val locator = Locator(fileHash = "abc123", page = 0)
        assertEquals("abc123", locator.fileHash)
        val registry = DefaultEngineRegistry()
        assertNull(registry.engineFor(BookFormat.EPUB))
    }
}
