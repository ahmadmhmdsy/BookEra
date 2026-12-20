package app.bookera.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.bookera.domain.model.AppLanguage
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.LibraryViewMode
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ShellThemePreset
import app.bookera.domain.model.StorageAccessTier
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `settings repository persists all shell, reader, and library preferences`() = runTest {
        // DataStore 1.1.7 fails to rename over an existing file on a Windows JVM; the gate allowlists this skip.
        assumeFalse(System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val dataStoreFile = File(tempFolder.newFolder(), "test_settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { dataStoreFile }
        )
        val repository = SettingsRepository(dataStore)

        assertEquals(AppSettings(), repository.settings.first())

        repository.setShellThemePreset(ShellThemePreset.SLATE_DARK)
        repository.setLanguage(AppLanguage.ARABIC)
        repository.setReaderColorMode(ReaderColorMode.TWILIGHT)
        repository.setReaderFont(ReaderFont.NOTO_NASKH_ARABIC)
        repository.setFontSizeSp(22f)
        repository.setLineSpacing(1.8f)
        repository.setMargins(horizontalDp = 28, verticalDp = 24)
        repository.setAlignment(ReaderAlignment.JUSTIFY)
        repository.setHyphenation(false)
        repository.setPageTurnDirection(PageTurnDirection.RTL)
        repository.setLibraryViewMode(LibraryViewMode.GRID)
        repository.setLibrarySort(LibrarySortOption.TITLE, ascending = true)
        repository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
        repository.addExcludedFolder("/storage/emulated/0/Podcasts/")
        repository.addStandaloneDocumentUris(listOf("content://provider/book1.epub"))
        repository.setActiveReaderFileHash("hash-open-book")

        val updated = repository.settings.first()
        assertEquals(ShellThemePreset.SLATE_DARK, updated.shellThemePreset)
        assertEquals(AppLanguage.ARABIC, updated.language)
        assertEquals(ReaderColorMode.TWILIGHT, updated.readerColorMode)
        assertEquals(ReaderFont.NOTO_NASKH_ARABIC, updated.readerFont)
        assertEquals(22f, updated.fontSizeSp)
        assertEquals(1.8f, updated.lineSpacing)
        assertEquals(28, updated.marginHorizontalDp)
        assertEquals(24, updated.marginVerticalDp)
        assertEquals(ReaderAlignment.JUSTIFY, updated.alignment)
        assertEquals(false, updated.hyphenation)
        assertEquals(PageTurnDirection.RTL, updated.pageTurnDirection)
        assertEquals(LibraryViewMode.GRID, updated.libraryViewMode)
        assertEquals(LibrarySortOption.TITLE, updated.librarySortOption)
        assertEquals(true, updated.librarySortAscending)
        assertEquals(StorageAccessTier.ALL_FILES, updated.storageAccessTier)
        assertEquals(setOf("/storage/emulated/0/Podcasts"), updated.excludedFolders)
        assertEquals(setOf("content://provider/book1.epub"), updated.standaloneDocumentUris)
        assertEquals("hash-open-book", updated.activeReaderFileHash)
        assertEquals("hash-open-book", repository.getActiveReaderFileHash())

        repository.setActiveReaderFileHash("   ")
        assertEquals(null, repository.getActiveReaderFileHash())

        repository.setActiveReaderFileHash("hash-second")
        assertEquals("hash-second", repository.getActiveReaderFileHash())
        repository.setActiveReaderFileHash(null)
        assertEquals(null, repository.getActiveReaderFileHash())

        // New reader settings fields & custom font lifecycle
        repository.setFontWeight(app.bookera.domain.model.ReaderFontWeight.MEDIUM)
        repository.setParagraphIndentEm(1.2f)
        repository.setParagraphSpacingEm(0.95f)
        repository.setArabicAlignment(ReaderAlignment.JUSTIFY)
        repository.setBrightnessFollowSystem(false)
        repository.setManualBrightness(-0.4f)
        repository.setReaderOrientation(app.bookera.domain.model.ReaderOrientation.LANDSCAPE)
        repository.setKeepScreenOn(false)
        repository.setVolumeKeysTurnPages(true)

        val customFont = app.bookera.domain.model.ImportedFont(
            id = "font-custom-1",
            displayName = "Custom Serif",
            fileName = "custom_serif.ttf",
            filePath = "/tmp/custom_serif.ttf"
        )
        repository.addImportedFont(customFont, selectImmediately = true)

        val withCustom = repository.settings.first()
        assertEquals(app.bookera.domain.model.ReaderFontWeight.MEDIUM, withCustom.fontWeight)
        assertEquals(1.2f, withCustom.paragraphIndentEm, 0.001f)
        assertEquals(0.95f, withCustom.paragraphSpacingEm, 0.001f)
        assertEquals(ReaderAlignment.JUSTIFY, withCustom.arabicAlignment)
        assertEquals(false, withCustom.brightnessFollowSystem)
        assertEquals(-0.4f, withCustom.manualBrightness, 0.001f)
        assertEquals(app.bookera.domain.model.ReaderOrientation.LANDSCAPE, withCustom.readerOrientation)
        assertEquals(false, withCustom.keepScreenOn)
        assertEquals(true, withCustom.volumeKeysTurnPages)
        assertEquals("font-custom-1", withCustom.activeCustomFontId)
        assertEquals(listOf(customFont), withCustom.importedFonts)

        // Removing active custom font resets activeCustomFontId to null
        repository.removeImportedFont("font-custom-1")
        val afterRemoval = repository.settings.first()
        assertEquals(null, afterRemoval.activeCustomFontId)
        assertEquals(emptyList<app.bookera.domain.model.ImportedFont>(), afterRemoval.importedFonts)
    }
}
