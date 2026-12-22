package app.bookera.ui.screens.reader

import android.net.Uri
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.SpeechController
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.speech.DefaultSpeechController
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Saves reader settings and applies their changes to the open book. */
internal class ReaderSettingsBridge(
    private val session: ReaderSession,
    private val settingsRepository: SettingsRepository,
    private val fontImporter: CustomFontImporter?,
    private val speechController: SpeechController,
    private val loader: ReaderDocumentLoader
) {

    fun observeSettings() {
        session.scope.launch {
            settingsRepository.settings
                .distinctUntilChanged()
                .collect { newSettings ->
                    val oldSettings = session.uiState.value.settings
                    session.uiState.update { state ->
                        if (state.isBrightnessGestureActive) {
                            state.copy(settings = newSettings)
                        } else {
                            state.copy(
                                settings = newSettings,
                                activeBrightnessFollowSystem = newSettings.brightnessFollowSystem,
                                activeManualBrightness = newSettings.manualBrightness
                            )
                        }
                    }
                    val doc = session.openedDocument ?: return@collect
                    val turnDirChanged = oldSettings.pageTurnDirection != newSettings.pageTurnDirection
                    if (doc.layoutKind == LayoutKind.REFLOWABLE && session.currentUnitModel != null) {
                        val layoutChanged =
                            oldSettings.readerFont != newSettings.readerFont ||
                                oldSettings.activeCustomFontId != newSettings.activeCustomFontId ||
                                oldSettings.importedFonts != newSettings.importedFonts ||
                                oldSettings.fontSizeSp != newSettings.fontSizeSp ||
                                oldSettings.fontWeight != newSettings.fontWeight ||
                                oldSettings.lineSpacing != newSettings.lineSpacing ||
                                oldSettings.marginHorizontalDp != newSettings.marginHorizontalDp ||
                                oldSettings.marginVerticalDp != newSettings.marginVerticalDp ||
                                oldSettings.paragraphIndentEm != newSettings.paragraphIndentEm ||
                                oldSettings.paragraphSpacingEm != newSettings.paragraphSpacingEm ||
                                oldSettings.alignment != newSettings.alignment ||
                                oldSettings.arabicAlignment != newSettings.arabicAlignment ||
                                oldSettings.hyphenation != newSettings.hyphenation ||
                                oldSettings.readerColorMode != newSettings.readerColorMode

                        if (turnDirChanged) {
                            loader.updatePageTurnDirectionOnly(newSettings)
                        }
                        if (layoutChanged) {
                            loader.repaginatePreservingCharOffset()
                        }
                    } else if (doc.layoutKind == LayoutKind.PAGED) {
                        if (turnDirChanged) {
                            loader.updatePageTurnDirectionOnly(newSettings)
                        }
                    }
                    (speechController as? DefaultSpeechController)?.let { ctrl ->
                        ctrl.setSpeechRate(newSettings.ttsSpeechRate)
                        ctrl.setPitch(newSettings.ttsPitch)
                    }
                }
        }
    }

    fun setReaderColorMode(mode: ReaderColorMode) {
        session.scope.launch { settingsRepository.setReaderColorMode(mode) }
    }

    fun setReaderFont(font: ReaderFont) {
        session.scope.launch { settingsRepository.setReaderFont(font) }
    }

    fun selectCustomFont(fontId: String) {
        session.scope.launch { settingsRepository.selectCustomFont(fontId) }
    }

    fun importCustomFont(uri: Uri) {
        val importer = fontImporter ?: return
        session.scope.launch {
            session.uiState.update { it.copy(isImportingFont = true, fontImportError = null) }
            val result = importer.importFromUri(uri)
            result.onSuccess { imported ->
                settingsRepository.addImportedFont(imported, selectImmediately = true)
                session.uiState.update { it.copy(isImportingFont = false, fontImportError = null) }
            }.onFailure { err ->
                session.uiState.update {
                    it.copy(
                        isImportingFont = false,
                        fontImportError = err.message ?: "Failed to import font"
                    )
                }
            }
        }
    }

    fun removeCustomFont(font: ImportedFont) {
        session.scope.launch {
            settingsRepository.removeImportedFont(font.id)
            fontImporter?.deleteFontFile(font)
        }
    }

    fun clearFontImportError() {
        session.uiState.update { it.copy(fontImportError = null) }
    }

    fun setFontSizeSp(sizeSp: Float) {
        session.scope.launch { settingsRepository.setFontSizeSp(sizeSp) }
    }

    fun setFontWeight(weight: ReaderFontWeight) {
        session.scope.launch { settingsRepository.setFontWeight(weight) }
    }

    fun setLineSpacing(multiplier: Float) {
        session.scope.launch { settingsRepository.setLineSpacing(multiplier) }
    }

    fun setMargins(horizontalDp: Int, verticalDp: Int) {
        session.scope.launch { settingsRepository.setMargins(horizontalDp, verticalDp) }
    }

    fun setParagraphIndentEm(indentEm: Float) {
        session.scope.launch { settingsRepository.setParagraphIndentEm(indentEm) }
    }

    fun setParagraphSpacingEm(spacingEm: Float) {
        session.scope.launch { settingsRepository.setParagraphSpacingEm(spacingEm) }
    }

    fun setAlignment(alignment: ReaderAlignment) {
        val isArabic = session.uiState.value.isCurrentBookArabic
        session.scope.launch {
            if (isArabic) {
                settingsRepository.setArabicAlignment(alignment)
            } else {
                settingsRepository.setAlignment(alignment)
            }
        }
    }

    fun setHyphenation(enabled: Boolean) {
        session.scope.launch { settingsRepository.setHyphenation(enabled) }
    }

    fun setPageTurnDirection(direction: PageTurnDirection) {
        session.scope.launch { settingsRepository.setPageTurnDirection(direction) }
    }

    fun setContinuousScroll(enabled: Boolean) {
        session.scope.launch { settingsRepository.setContinuousScroll(enabled) }
    }

    fun setBrightnessFollowSystem(followSystem: Boolean) {
        session.uiState.update {
            it.copy(
                activeBrightnessFollowSystem = followSystem,
                isBrightnessGestureActive = false
            )
        }
        session.scope.launch { settingsRepository.setBrightnessFollowSystem(followSystem) }
    }

    fun setManualBrightness(brightness: Float) {
        val clamped = brightness.coerceIn(-0.75f, 1.0f)
        session.uiState.update {
            it.copy(
                activeBrightnessFollowSystem = false,
                activeManualBrightness = clamped
            )
        }
        session.scope.launch { settingsRepository.setManualBrightness(clamped) }
    }

    fun adjustBrightnessByDelta(delta: Float) {
        val state = session.uiState.value
        val base = if (state.activeBrightnessFollowSystem) {
            state.settings.manualBrightness.coerceIn(0.05f, 1.0f)
        } else {
            state.activeManualBrightness
        }
        val next = (base + delta).coerceIn(-0.75f, 1.0f)
        session.uiState.update {
            it.copy(
                activeBrightnessFollowSystem = false,
                activeManualBrightness = next
            )
        }
    }

    fun setBrightnessGestureActive(active: Boolean) {
        val current = session.uiState.value
        session.uiState.update { it.copy(isBrightnessGestureActive = active) }
        if (!active && !current.activeBrightnessFollowSystem) {
            val committed = current.activeManualBrightness.coerceIn(-0.75f, 1.0f)
            session.scope.launch { settingsRepository.setManualBrightness(committed) }
        }
    }

    fun setReaderOrientation(orientation: ReaderOrientation) {
        session.scope.launch { settingsRepository.setReaderOrientation(orientation) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        session.scope.launch { settingsRepository.setKeepScreenOn(enabled) }
    }

    fun setVolumeKeysTurnPages(enabled: Boolean) {
        session.scope.launch { settingsRepository.setVolumeKeysTurnPages(enabled) }
    }
}
