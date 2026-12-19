package app.bookera.core.contracts

import kotlinx.coroutines.flow.StateFlow

interface SpeechController {
    val state: StateFlow<SpeechState>
    fun speak(fileHash: String, from: Locator)
    fun pause(); fun resume(); fun stop()
    fun next(); fun previous()
}
data class SpeechState(val isSpeaking: Boolean = false, val current: Locator? = null, val error: String? = null)
