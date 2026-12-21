package app.bookera.data.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

data class TtsEngineSummary(
    val label: String,
    val packageName: String,
    val isDefault: Boolean
)

data class TtsVoiceSummary(
    val name: String,
    val languageTag: String,
    val networkRequired: Boolean
) {
    val isArabic: Boolean
        get() = isArabicLanguageTag(languageTag)
}

data class TtsInspectionState(
    val isLoading: Boolean = true,
    val engines: List<TtsEngineSummary> = emptyList(),
    val voices: List<TtsVoiceSummary> = emptyList(),
    val currentEnginePackage: String? = null,
    val initStatusCode: Int? = null
)

data class TtsVoiceGroups(
    val arabicVoices: List<TtsVoiceSummary>,
    val otherLocalVoices: List<TtsVoiceSummary>,
    val otherNetworkVoices: List<TtsVoiceSummary>
) {
    val totalCount: Int
        get() = arabicVoices.size + otherLocalVoices.size + otherNetworkVoices.size
    val localCount: Int
        get() = arabicVoices.count { !it.networkRequired } + otherLocalVoices.size
    val networkCount: Int
        get() = arabicVoices.count { it.networkRequired } + otherNetworkVoices.size
}

internal fun isArabicLanguageTag(languageTag: String): Boolean {
    if (languageTag.isBlank()) return false
    val primaryLanguage = languageTag.trim()
        .substringBefore('-')
        .substringBefore('_')
    return primaryLanguage.equals("ar", ignoreCase = true)
}

/**
 * Splits the engine's reported voices into the three lists shown in the
 * Voices & engines directory. Arabic voices appear once under "Arabic voices"
 * (each flagged local or network-required); the remaining voices are split by
 * whether they are local or require a network connection.
 */
fun groupTtsVoices(voices: List<TtsVoiceSummary>): TtsVoiceGroups {
    val arabic = voices
        .filter { it.isArabic }
        .sortedWith(compareBy({ it.networkRequired }, { it.languageTag }, { it.name }))
    val otherLocal = voices
        .filter { !it.isArabic && !it.networkRequired }
        .sortedWith(compareBy({ it.languageTag }, { it.name }))
    val otherNetwork = voices
        .filter { !it.isArabic && it.networkRequired }
        .sortedWith(compareBy({ it.languageTag }, { it.name }))
    return TtsVoiceGroups(
        arabicVoices = arabic,
        otherLocalVoices = otherLocal,
        otherNetworkVoices = otherNetwork
    )
}

/**
 * Queries the system TextToSpeech service once for its engines and voices.
 * Used by both the diagnostics screen and the user-facing Voices & engines
 * directory so the two never disagree about what the device reports.
 */
class TtsCatalogInspector(private val appContext: Context) {
    private var textToSpeech: TextToSpeech? = null
    private var closed = false

    fun inspect(
        onResult: (TtsInspectionState) -> Unit,
        onError: (Throwable) -> Unit = {}
    ) {
        if (closed) return
        runCatching {
            textToSpeech = TextToSpeech(appContext.applicationContext) { status ->
                if (closed) return@TextToSpeech
                val tts = textToSpeech
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    val defaultEngine = runCatching { tts.defaultEngine }.getOrNull()
                    val engines = runCatching {
                        tts.engines.map { info ->
                            TtsEngineSummary(
                                label = info.label,
                                packageName = info.name,
                                isDefault = info.name == defaultEngine
                            )
                        }.sortedBy { it.label.lowercase(Locale.ROOT) }
                    }.getOrDefault(emptyList())

                    val voices = runCatching {
                        tts.voices.orEmpty().map { voice ->
                            TtsVoiceSummary(
                                name = voice.name,
                                languageTag = voice.locale?.toLanguageTag().orEmpty(),
                                networkRequired = voice.isNetworkConnectionRequired
                            )
                        }.sortedWith(compareBy({ it.languageTag }, { it.name }))
                    }.getOrDefault(emptyList())

                    if (closed) return@TextToSpeech
                    onResult(
                        TtsInspectionState(
                            isLoading = false,
                            engines = engines,
                            voices = voices,
                            currentEnginePackage = defaultEngine,
                            initStatusCode = status
                        )
                    )
                } else {
                    onResult(
                        TtsInspectionState(
                            isLoading = false,
                            initStatusCode = status
                        )
                    )
                }
            }
        }.onFailure { error ->
            if (!closed) onError(error)
        }
    }

    fun shutdown() {
        closed = true
        runCatching { textToSpeech?.shutdown() }
        textToSpeech = null
    }
}
