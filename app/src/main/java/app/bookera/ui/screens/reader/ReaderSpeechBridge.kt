package app.bookera.ui.screens.reader

import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.SpeechController
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.speech.DefaultSpeechController
import app.bookera.data.speech.SleepTimerMode
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Connects read-aloud to the open book: follows the spoken sentence and goes on to the next chapter. */
internal class ReaderSpeechBridge(
    private val session: ReaderSession,
    private val speechController: SpeechController,
    private val settingsRepository: SettingsRepository,
    private val loader: ReaderDocumentLoader,
    private val navigator: ReaderNavigator,
    private val annotations: ReaderAnnotationActions
) {

    fun observeSpeechState() {
        session.scope.launch {
            speechController.state.collect { speech ->
                session.uiState.update { it.copy(speechState = speech) }
            }
        }
        val defaultSpeech = speechController as? DefaultSpeechController ?: return
        defaultSpeech.addUnitCompletedListener(session.fileHash) { completedUnitIdx ->
            handleSpeechUnitCompleted(session.fileHash, completedUnitIdx)
        }
        session.scope.launch {
            defaultSpeech.sessionState.collect { speechSession ->
                val ready = session.uiState.value.contentState as? ReaderContentState.Ready
                val currentFileHash = session.activeBook?.fileHash ?: session.fileHash
                val sentence = speechSession.currentSentence
                val spokenRange = if (
                    speechSession.isActive &&
                    speechSession.fileHash == currentFileHash &&
                    ready != null &&
                    ready.layoutKind == LayoutKind.REFLOWABLE &&
                    speechSession.unitIndex == ready.currentUnitIndex &&
                    sentence != null
                ) {
                    TextRangeSelection(
                        unitIndex = speechSession.unitIndex,
                        startOffset = sentence.startOffset,
                        endOffset = sentence.endOffset
                    )
                } else {
                    null
                }
                session.uiState.update {
                    it.copy(
                        speechSessionState = speechSession,
                        spokenSentenceRange = spokenRange
                    )
                }
                if (
                    speechSession.isActive &&
                    (speechSession.isPlaying || speechSession.isPaused) &&
                    speechSession.fileHash == currentFileHash &&
                    ready != null &&
                    ready.layoutKind == LayoutKind.REFLOWABLE &&
                    !ready.isLoadingUnit &&
                    speechSession.unitIndex == ready.currentUnitIndex &&
                    sentence != null
                ) {
                    val paginated = ready.paginatedUnit
                    if (paginated != null) {
                        val targetPage = paginated.pageForCharOffset(sentence.startOffset)
                        if (targetPage != ready.currentPageInUnit) {
                            navigator.goToPageInUnit(targetPage)
                        }
                    }
                }
            }
        }
    }

    fun readAloudFromSelection() {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val selection = session.uiState.value.activeSelection ?: return
        if (ready.layoutKind != LayoutKind.REFLOWABLE || session.currentUnitPlainText.isEmpty()) return

        val start = selection.normalizedStart.coerceIn(0, session.currentUnitPlainText.length)
        startSpeechOnLoadedUnit(ready, startCharOffset = start, fallbackHighlight = session.uiState.value.selectedText)
        annotations.clearSelection()
    }

    fun startReadAloudFromCurrentPage() {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind != LayoutKind.REFLOWABLE || session.currentUnitPlainText.isEmpty()) return
        startSpeechOnLoadedUnit(ready, startCharOffset = ready.currentCharOffset)
    }

    fun togglePlayPauseReadAloud() {
        val defaultSpeech = speechController as? DefaultSpeechController
        if (defaultSpeech != null) {
            defaultSpeech.togglePlayPause()
        } else if (session.uiState.value.speechState.isSpeaking) {
            speechController.pause()
        } else {
            speechController.resume()
        }
    }

    fun previousSpokenSentence() {
        speechController.previous()
    }

    fun nextSpokenSentence() {
        speechController.next()
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        (speechController as? DefaultSpeechController)?.setSpeechRate(clamped)
        session.scope.launch { settingsRepository.setTtsSpeechRate(clamped) }
    }

    fun setSpeechPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        (speechController as? DefaultSpeechController)?.setPitch(clamped)
        session.scope.launch { settingsRepository.setTtsPitch(clamped) }
    }

    fun setSleepTimer(mode: SleepTimerMode) {
        (speechController as? DefaultSpeechController)?.setSleepTimer(mode)
    }

    fun dismissMissingVoicePrompt() {
        (speechController as? DefaultSpeechController)?.dismissMissingVoicePrompt()
    }

    fun stopReadAloud() {
        speechController.stop()
    }

    private fun startSpeechOnLoadedUnit(
        ready: ReaderContentState.Ready,
        startCharOffset: Int,
        fallbackHighlight: String? = null
    ) {
        val book = session.activeBook ?: return
        val doc = session.openedDocument ?: return
        val unitText = session.currentUnitPlainText
        if (unitText.isBlank()) return

        val clampedStart = startCharOffset.coerceIn(0, unitText.length)
        val href = session.currentUnitHref ?: session.tocHrefForUnit(doc, ready.currentUnitIndex)
        val defaultSpeech = speechController as? DefaultSpeechController
        if (defaultSpeech != null) {
            val currentSettings = session.uiState.value.settings
            defaultSpeech.setSpeechRate(currentSettings.ttsSpeechRate)
            defaultSpeech.setPitch(currentSettings.ttsPitch)
            defaultSpeech.startReadingUnit(
                fileHash = book.fileHash,
                unitIndex = ready.currentUnitIndex,
                unitHref = href,
                unitText = unitText,
                startCharOffset = clampedStart,
                bookLanguage = session.uiState.value.bookLanguage,
                unitLanguage = session.currentUnitModel?.language,
                totalProgressionFn = { unitIdx, unitProg -> session.computeTotalProgression(unitIdx, unitProg) }
            )
        } else {
            val speakContent = unitText.substring(clampedStart).trim()
            if (speakContent.isEmpty()) return
            val prog = (clampedStart.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
            val locator = Locator(
                fileHash = book.fileHash,
                href = href,
                charOffset = clampedStart,
                progression = prog,
                totalProgression = session.computeTotalProgression(ready.currentUnitIndex, prog),
                highlight = fallbackHighlight ?: speakContent
            )
            speechController.speak(book.fileHash, locator)
        }
    }

    private fun handleSpeechUnitCompleted(completedFileHash: String, completedUnitIdx: Int) {
        val doc = session.openedDocument ?: run {
            speechController.stop()
            return
        }
        val book = session.activeBook ?: run {
            speechController.stop()
            return
        }
        if (completedFileHash != book.fileHash || doc.layoutKind != LayoutKind.REFLOWABLE) {
            speechController.stop()
            return
        }
        val nextUnitIdx = completedUnitIdx + 1
        if (nextUnitIdx >= doc.units) {
            speechController.stop()
            return
        }
        session.scope.launch {
            loader.loadUnit(
                doc = doc,
                unitIndex = nextUnitIdx,
                targetCharOffset = 0,
                landOnLastPage = false,
                scheduleSave = true,
                autoAdvanceSpeech = true
            )
            val readyAfter = session.uiState.value.contentState as? ReaderContentState.Ready
            if (readyAfter != null && readyAfter.currentUnitIndex == nextUnitIdx && session.currentUnitPlainText.isNotBlank()) {
                startSpeechOnLoadedUnit(readyAfter, startCharOffset = 0)
            } else if (nextUnitIdx + 1 < doc.units) {
                handleSpeechUnitCompleted(book.fileHash, nextUnitIdx)
            } else {
                speechController.stop()
            }
        }
    }

    fun pauseIfSpeaking() {
        if (session.uiState.value.speechSessionState.isPlaying || session.uiState.value.speechState.isSpeaking) {
            speechController.pause()
        }
    }

    fun close() {
        (speechController as? DefaultSpeechController)?.removeUnitCompletedListener(session.fileHash)
        speechController.stop()
    }
}
