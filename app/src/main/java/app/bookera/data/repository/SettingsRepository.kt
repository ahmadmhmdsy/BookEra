package app.bookera.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.bookera.domain.model.AppLanguage
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.LibraryViewMode
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import app.bookera.domain.model.ShellThemePreset
import app.bookera.domain.model.StorageAccessTier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.bookEraSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bookera_settings"
)

class SettingsRepository internal constructor(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.applicationContext.bookEraSettingsDataStore)

    private object Keys {
        val SHELL_THEME_PRESET = stringPreferencesKey("shell_theme_preset")
        val LANGUAGE = stringPreferencesKey("app_language")
        val READER_COLOR_MODE = stringPreferencesKey("reader_color_mode")
        val READER_FONT = stringPreferencesKey("reader_font")
        val ACTIVE_CUSTOM_FONT_ID = stringPreferencesKey("active_custom_font_id")
        val IMPORTED_FONTS_JSON = stringPreferencesKey("imported_fonts_json")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val FONT_WEIGHT = stringPreferencesKey("reader_font_weight")
        val LINE_SPACING = floatPreferencesKey("line_spacing")
        val MARGIN_HORIZONTAL_DP = intPreferencesKey("margin_horizontal_dp")
        val MARGIN_VERTICAL_DP = intPreferencesKey("margin_vertical_dp")
        val PARAGRAPH_INDENT_EM = floatPreferencesKey("paragraph_indent_em")
        val PARAGRAPH_SPACING_EM = floatPreferencesKey("paragraph_spacing_em")
        val ALIGNMENT = stringPreferencesKey("reader_alignment")
        val ARABIC_ALIGNMENT = stringPreferencesKey("reader_arabic_alignment")
        val HYPHENATION = booleanPreferencesKey("reader_hyphenation")
        val PAGE_TURN_DIRECTION = stringPreferencesKey("page_turn_direction")
        val CONTINUOUS_SCROLL = booleanPreferencesKey("reader_continuous_scroll")
        val BRIGHTNESS_FOLLOW_SYSTEM = booleanPreferencesKey("reader_brightness_follow_system")
        val MANUAL_BRIGHTNESS = floatPreferencesKey("reader_manual_brightness")
        val READER_ORIENTATION = stringPreferencesKey("reader_orientation")
        val KEEP_SCREEN_ON = booleanPreferencesKey("reader_keep_screen_on")
        val VOLUME_KEYS_TURN_PAGES = booleanPreferencesKey("reader_volume_keys_turn_pages")
        val TTS_SPEECH_RATE = floatPreferencesKey("reader_tts_speech_rate")
        val TTS_PITCH = floatPreferencesKey("reader_tts_pitch")
        val LIBRARY_VIEW_MODE = stringPreferencesKey("library_view_mode")
        val LIBRARY_SORT_OPTION = stringPreferencesKey("library_sort_option")
        val LIBRARY_SORT_ASCENDING = booleanPreferencesKey("library_sort_ascending")
        val STORAGE_ACCESS_TIER = stringPreferencesKey("storage_access_tier")
        val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")
        val STANDALONE_DOCUMENT_URIS = stringSetPreferencesKey("standalone_document_uris")
        val ACTIVE_READER_FILE_HASH = stringPreferencesKey("active_reader_file_hash")
    }

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        val importedFonts = parseImportedFonts(prefs[Keys.IMPORTED_FONTS_JSON])
        val customId = prefs[Keys.ACTIVE_CUSTOM_FONT_ID]?.takeIf { id ->
            importedFonts.any { it.id == id }
        }
        AppSettings(
            shellThemePreset = ShellThemePreset.fromKey(prefs[Keys.SHELL_THEME_PRESET]),
            language = AppLanguage.fromTag(prefs[Keys.LANGUAGE]),
            readerColorMode = ReaderColorMode.fromKey(prefs[Keys.READER_COLOR_MODE]),
            readerFont = ReaderFont.fromKey(prefs[Keys.READER_FONT]),
            activeCustomFontId = customId,
            importedFonts = importedFonts,
            fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 18f,
            fontWeight = ReaderFontWeight.fromKey(prefs[Keys.FONT_WEIGHT]),
            lineSpacing = prefs[Keys.LINE_SPACING] ?: 1.45f,
            marginHorizontalDp = prefs[Keys.MARGIN_HORIZONTAL_DP] ?: 20,
            marginVerticalDp = prefs[Keys.MARGIN_VERTICAL_DP] ?: 16,
            paragraphIndentEm = prefs[Keys.PARAGRAPH_INDENT_EM] ?: 0f,
            paragraphSpacingEm = prefs[Keys.PARAGRAPH_SPACING_EM] ?: 0.65f,
            alignment = ReaderAlignment.fromKey(prefs[Keys.ALIGNMENT]),
            arabicAlignment = ReaderAlignment.fromKey(prefs[Keys.ARABIC_ALIGNMENT]),
            hyphenation = prefs[Keys.HYPHENATION] ?: true,
            pageTurnDirection = PageTurnDirection.fromKey(prefs[Keys.PAGE_TURN_DIRECTION]),
            continuousScroll = prefs[Keys.CONTINUOUS_SCROLL] ?: false,
            brightnessFollowSystem = prefs[Keys.BRIGHTNESS_FOLLOW_SYSTEM] ?: true,
            manualBrightness = (prefs[Keys.MANUAL_BRIGHTNESS] ?: 0.7f).coerceIn(-0.75f, 1.0f),
            readerOrientation = ReaderOrientation.fromKey(prefs[Keys.READER_ORIENTATION]),
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            volumeKeysTurnPages = prefs[Keys.VOLUME_KEYS_TURN_PAGES] ?: false,
            ttsSpeechRate = (prefs[Keys.TTS_SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.0f),
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.5f, 2.0f),
            libraryViewMode = LibraryViewMode.fromKey(prefs[Keys.LIBRARY_VIEW_MODE]),
            librarySortOption = LibrarySortOption.fromKey(prefs[Keys.LIBRARY_SORT_OPTION]),
            librarySortAscending = prefs[Keys.LIBRARY_SORT_ASCENDING] ?: false,
            storageAccessTier = StorageAccessTier.fromKey(prefs[Keys.STORAGE_ACCESS_TIER]),
            excludedFolders = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet(),
            standaloneDocumentUris = prefs[Keys.STANDALONE_DOCUMENT_URIS] ?: emptySet(),
            activeReaderFileHash = prefs[Keys.ACTIVE_READER_FILE_HASH]
        )
    }

    val shellThemePreset: Flow<ShellThemePreset> = settings.map { it.shellThemePreset }

    suspend fun setShellThemePreset(preset: ShellThemePreset) {
        dataStore.edit { it[Keys.SHELL_THEME_PRESET] = preset.storageKey }
    }

    suspend fun setLanguage(language: AppLanguage) {
        dataStore.edit { prefs ->
            val tag = language.languageTag
            if (tag == null) {
                prefs.remove(Keys.LANGUAGE)
            } else {
                prefs[Keys.LANGUAGE] = tag
            }
        }
    }

    suspend fun setReaderColorMode(mode: ReaderColorMode) {
        dataStore.edit { it[Keys.READER_COLOR_MODE] = mode.storageKey }
    }

    suspend fun setReaderFont(font: ReaderFont) {
        dataStore.edit {
            it[Keys.READER_FONT] = font.storageKey
            it.remove(Keys.ACTIVE_CUSTOM_FONT_ID)
        }
    }

    suspend fun selectCustomFont(fontId: String) {
        dataStore.edit { it[Keys.ACTIVE_CUSTOM_FONT_ID] = fontId }
    }

    suspend fun addImportedFont(font: ImportedFont, selectImmediately: Boolean = true) {
        dataStore.edit { prefs ->
            val current = parseImportedFonts(prefs[Keys.IMPORTED_FONTS_JSON])
            val updated = current.filterNot { it.id == font.id } + font
            prefs[Keys.IMPORTED_FONTS_JSON] = Json.encodeToString(updated)
            if (selectImmediately) {
                prefs[Keys.ACTIVE_CUSTOM_FONT_ID] = font.id
            }
        }
    }

    suspend fun removeImportedFont(fontId: String) {
        dataStore.edit { prefs ->
            val current = parseImportedFonts(prefs[Keys.IMPORTED_FONTS_JSON])
            val updated = current.filterNot { it.id == fontId }
            prefs[Keys.IMPORTED_FONTS_JSON] = Json.encodeToString(updated)
            if (prefs[Keys.ACTIVE_CUSTOM_FONT_ID] == fontId) {
                prefs.remove(Keys.ACTIVE_CUSTOM_FONT_ID)
            }
        }
    }

    suspend fun setFontSizeSp(sizeSp: Float) {
        dataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(10f, 48f) }
    }

    suspend fun setFontWeight(weight: ReaderFontWeight) {
        dataStore.edit { it[Keys.FONT_WEIGHT] = weight.storageKey }
    }

    suspend fun setLineSpacing(multiplier: Float) {
        dataStore.edit { it[Keys.LINE_SPACING] = multiplier.coerceIn(1.0f, 2.6f) }
    }

    suspend fun setMargins(horizontalDp: Int, verticalDp: Int) {
        dataStore.edit {
            it[Keys.MARGIN_HORIZONTAL_DP] = horizontalDp.coerceIn(0, 64)
            it[Keys.MARGIN_VERTICAL_DP] = verticalDp.coerceIn(0, 64)
        }
    }

    suspend fun setParagraphIndentEm(indentEm: Float) {
        dataStore.edit { it[Keys.PARAGRAPH_INDENT_EM] = indentEm.coerceIn(0f, 3.0f) }
    }

    suspend fun setParagraphSpacingEm(spacingEm: Float) {
        dataStore.edit { it[Keys.PARAGRAPH_SPACING_EM] = spacingEm.coerceIn(0f, 2.5f) }
    }

    suspend fun setAlignment(alignment: ReaderAlignment) {
        dataStore.edit { it[Keys.ALIGNMENT] = alignment.storageKey }
    }

    suspend fun setArabicAlignment(alignment: ReaderAlignment) {
        dataStore.edit { it[Keys.ARABIC_ALIGNMENT] = alignment.storageKey }
    }

    suspend fun setHyphenation(enabled: Boolean) {
        dataStore.edit { it[Keys.HYPHENATION] = enabled }
    }

    suspend fun setPageTurnDirection(direction: PageTurnDirection) {
        dataStore.edit { it[Keys.PAGE_TURN_DIRECTION] = direction.storageKey }
    }

    suspend fun setContinuousScroll(enabled: Boolean) {
        dataStore.edit { it[Keys.CONTINUOUS_SCROLL] = enabled }
    }

    suspend fun setBrightnessFollowSystem(followSystem: Boolean) {
        dataStore.edit { it[Keys.BRIGHTNESS_FOLLOW_SYSTEM] = followSystem }
    }

    suspend fun setManualBrightness(brightness: Float) {
        dataStore.edit {
            it[Keys.BRIGHTNESS_FOLLOW_SYSTEM] = false
            it[Keys.MANUAL_BRIGHTNESS] = brightness.coerceIn(-0.75f, 1.0f)
        }
    }

    suspend fun setReaderOrientation(orientation: ReaderOrientation) {
        dataStore.edit { it[Keys.READER_ORIENTATION] = orientation.storageKey }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        dataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setVolumeKeysTurnPages(enabled: Boolean) {
        dataStore.edit { it[Keys.VOLUME_KEYS_TURN_PAGES] = enabled }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        dataStore.edit { it[Keys.TTS_SPEECH_RATE] = rate.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setTtsPitch(pitch: Float) {
        dataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.5f, 2.0f) }
    }

    private fun parseImportedFonts(raw: String?): List<ImportedFont> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { Json.decodeFromString<List<ImportedFont>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun setLibraryViewMode(viewMode: LibraryViewMode) {
        dataStore.edit { it[Keys.LIBRARY_VIEW_MODE] = viewMode.storageKey }
    }

    suspend fun setLibrarySort(option: LibrarySortOption, ascending: Boolean) {
        dataStore.edit {
            it[Keys.LIBRARY_SORT_OPTION] = option.storageKey
            it[Keys.LIBRARY_SORT_ASCENDING] = ascending
        }
    }

    suspend fun setStorageAccessTier(tier: StorageAccessTier) {
        dataStore.edit { it[Keys.STORAGE_ACCESS_TIER] = tier.storageKey }
    }

    suspend fun addExcludedFolder(path: String) {
        val normalized = path.trim().trimEnd('/')
        if (normalized.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet()
            prefs[Keys.EXCLUDED_FOLDERS] = current + normalized
        }
    }

    suspend fun removeExcludedFolder(path: String) {
        val normalized = path.trim().trimEnd('/')
        dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet()
            prefs[Keys.EXCLUDED_FOLDERS] = current - path - normalized
        }
    }

    suspend fun addStandaloneDocumentUris(uris: Collection<String>) {
        if (uris.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.STANDALONE_DOCUMENT_URIS] ?: emptySet()
            prefs[Keys.STANDALONE_DOCUMENT_URIS] = current + uris
        }
    }

    suspend fun removeStandaloneDocumentUri(uri: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.STANDALONE_DOCUMENT_URIS] ?: emptySet()
            prefs[Keys.STANDALONE_DOCUMENT_URIS] = current - uri
        }
    }

    suspend fun getActiveReaderFileHash(): String? =
        dataStore.data.first()[Keys.ACTIVE_READER_FILE_HASH]

    suspend fun setActiveReaderFileHash(fileHash: String?) {
        dataStore.edit { prefs ->
            val normalized = fileHash?.trim()?.takeIf { it.isNotEmpty() }
            if (normalized == null) {
                prefs.remove(Keys.ACTIVE_READER_FILE_HASH)
            } else {
                prefs[Keys.ACTIVE_READER_FILE_HASH] = normalized
            }
        }
    }

    suspend fun applyRestoredSettings(
        restored: AppSettings,
        restoredFonts: List<ImportedFont>
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.SHELL_THEME_PRESET] = restored.shellThemePreset.storageKey
            val tag = restored.language.languageTag
            if (tag == null) {
                prefs.remove(Keys.LANGUAGE)
            } else {
                prefs[Keys.LANGUAGE] = tag
            }
            prefs[Keys.READER_COLOR_MODE] = restored.readerColorMode.storageKey
            prefs[Keys.READER_FONT] = restored.readerFont.storageKey

            val existingFonts = parseImportedFonts(prefs[Keys.IMPORTED_FONTS_JSON])
            val mergedById = LinkedHashMap<String, ImportedFont>()
            existingFonts.forEach { mergedById[it.id] = it }
            restoredFonts.forEach { mergedById[it.id] = it }
            val mergedFonts = mergedById.values.toList()
            prefs[Keys.IMPORTED_FONTS_JSON] = Json.encodeToString(mergedFonts)

            val restoredCustomId = restored.activeCustomFontId?.takeIf { id ->
                mergedFonts.any { it.id == id }
            }
            if (restoredCustomId != null) {
                prefs[Keys.ACTIVE_CUSTOM_FONT_ID] = restoredCustomId
            } else {
                prefs.remove(Keys.ACTIVE_CUSTOM_FONT_ID)
            }

            prefs[Keys.FONT_SIZE_SP] = restored.fontSizeSp.coerceIn(10f, 48f)
            prefs[Keys.FONT_WEIGHT] = restored.fontWeight.storageKey
            prefs[Keys.LINE_SPACING] = restored.lineSpacing.coerceIn(1.0f, 2.6f)
            prefs[Keys.MARGIN_HORIZONTAL_DP] = restored.marginHorizontalDp.coerceIn(0, 64)
            prefs[Keys.MARGIN_VERTICAL_DP] = restored.marginVerticalDp.coerceIn(0, 64)
            prefs[Keys.PARAGRAPH_INDENT_EM] = restored.paragraphIndentEm.coerceIn(0f, 3.0f)
            prefs[Keys.PARAGRAPH_SPACING_EM] = restored.paragraphSpacingEm.coerceIn(0f, 2.5f)
            prefs[Keys.ALIGNMENT] = restored.alignment.storageKey
            prefs[Keys.ARABIC_ALIGNMENT] = restored.arabicAlignment.storageKey
            prefs[Keys.HYPHENATION] = restored.hyphenation
            prefs[Keys.PAGE_TURN_DIRECTION] = restored.pageTurnDirection.storageKey
            prefs[Keys.CONTINUOUS_SCROLL] = restored.continuousScroll
            prefs[Keys.BRIGHTNESS_FOLLOW_SYSTEM] = restored.brightnessFollowSystem
            prefs[Keys.MANUAL_BRIGHTNESS] = restored.manualBrightness.coerceIn(-0.75f, 1.0f)
            prefs[Keys.READER_ORIENTATION] = restored.readerOrientation.storageKey
            prefs[Keys.KEEP_SCREEN_ON] = restored.keepScreenOn
            prefs[Keys.VOLUME_KEYS_TURN_PAGES] = restored.volumeKeysTurnPages
            prefs[Keys.TTS_SPEECH_RATE] = restored.ttsSpeechRate.coerceIn(0.5f, 2.0f)
            prefs[Keys.TTS_PITCH] = restored.ttsPitch.coerceIn(0.5f, 2.0f)
            prefs[Keys.LIBRARY_VIEW_MODE] = restored.libraryViewMode.storageKey
            prefs[Keys.LIBRARY_SORT_OPTION] = restored.librarySortOption.storageKey
            prefs[Keys.LIBRARY_SORT_ASCENDING] = restored.librarySortAscending
            if (restored.storageAccessTier != StorageAccessTier.UNSET) {
                prefs[Keys.STORAGE_ACCESS_TIER] = restored.storageAccessTier.storageKey
            }
            if (restored.excludedFolders.isNotEmpty()) {
                val existingExcluded = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet()
                prefs[Keys.EXCLUDED_FOLDERS] = existingExcluded + restored.excludedFolders
            }
        }
    }
}
