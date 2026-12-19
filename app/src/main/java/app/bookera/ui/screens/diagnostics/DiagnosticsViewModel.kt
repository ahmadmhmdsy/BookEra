package app.bookera.ui.screens.diagnostics

import android.content.Context
import android.os.Build
import android.os.Environment
import android.speech.tts.TextToSpeech
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.diagnostics.ScanStats
import app.bookera.data.diagnostics.ScanStatsTracker
import app.bookera.data.repository.LibraryRepository
import app.bookera.domain.model.FormatCount
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.WatchedFolder
import com.example.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class AllFilesAccessTier {
    GRANTED,
    NOT_GRANTED,
    NOT_APPLICABLE_LEGACY
}

data class TtsEngineSummary(
    val label: String,
    val packageName: String,
    val isDefault: Boolean
)

data class TtsVoiceSummary(
    val name: String,
    val languageTag: String,
    val networkRequired: Boolean
)

data class TtsInspectionState(
    val isLoading: Boolean = true,
    val engines: List<TtsEngineSummary> = emptyList(),
    val voices: List<TtsVoiceSummary> = emptyList(),
    val initStatusCode: Int? = null
)

data class DiagnosticsUiState(
    val appVersionName: String = BuildConfig.VERSION_NAME,
    val appVersionCode: Int = BuildConfig.VERSION_CODE,
    val applicationId: String = BuildConfig.APPLICATION_ID,
    val androidRelease: String = Build.VERSION.RELEASE,
    val androidSdk: Int = Build.VERSION.SDK_INT,
    val allFilesAccessTier: AllFilesAccessTier = AllFilesAccessTier.NOT_GRANTED,
    val watchedFolders: List<WatchedFolder> = emptyList(),
    val formatCounts: List<FormatCount> = emptyList(),
    val books: List<LibraryBook> = emptyList(),
    val scanStats: ScanStats = ScanStats(),
    val tts: TtsInspectionState = TtsInspectionState(),
    val logLines: List<String> = emptyList()
)

class DiagnosticsViewModel(
    private val appContext: Context,
    private val libraryRepository: LibraryRepository,
    private val logger: RingBufferLogger,
    scanStatsTracker: ScanStatsTracker
) : ViewModel() {

    private val ttsState = MutableStateFlow(TtsInspectionState())
    private var textToSpeech: TextToSpeech? = null

    init {
        logger.i("Diagnostics", "Opened Diagnostics screen")
        inspectTts()
    }

    val uiState: StateFlow<DiagnosticsUiState> = combine(
        libraryRepository.observeWatchedFolders(),
        libraryRepository.observeFormatsWithCounts(),
        libraryRepository.observeAllBooks(),
        scanStatsTracker.stats,
        ttsState,
        logger.entries
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val folders = values[0] as List<WatchedFolder>
        @Suppress("UNCHECKED_CAST")
        val formats = values[1] as List<FormatCount>
        @Suppress("UNCHECKED_CAST")
        val books = values[2] as List<LibraryBook>
        val scanStats = values[3] as ScanStats
        val tts = values[4] as TtsInspectionState
        val logs = logger.lastLines(200)

        DiagnosticsUiState(
            allFilesAccessTier = resolveAllFilesAccessTier(),
            watchedFolders = folders,
            formatCounts = formats,
            books = books,
            scanStats = scanStats,
            tts = tts,
            logLines = logs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiagnosticsUiState(
            allFilesAccessTier = resolveAllFilesAccessTier(),
            logLines = logger.lastLines(200)
        )
    )

    fun formatReport(): String {
        val state = uiState.value
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("=== BookEra Diagnostics Report ===")
            appendLine("App: ${state.applicationId} v${state.appVersionName} (${state.appVersionCode})")
            appendLine("Android: ${state.androidRelease} (API ${state.androidSdk})")
            appendLine()
            appendLine("[Storage Access]")
            appendLine("All-files access: ${state.allFilesAccessTier}")
            appendLine("SAF watched folders (${state.watchedFolders.size}):")
            state.watchedFolders.forEach { folder ->
                appendLine("  - ${folder.displayName} | ${folder.treeUri} | books=${folder.bookCount}")
            }
            appendLine()
            appendLine("[Scan Stats]")
            val scanTime = state.scanStats.lastScanAtMs?.let { dateFormat.format(Date(it)) } ?: "Never"
            val scanDuration = state.scanStats.lastScanDurationMs?.let { "${it} ms" } ?: "-"
            appendLine("Last scan: $scanTime (duration: $scanDuration)")
            appendLine()
            appendLine("[Books Per Format]")
            if (state.formatCounts.isEmpty()) {
                appendLine("  (none)")
            } else {
                state.formatCounts.forEach { fc ->
                    appendLine("  - ${fc.format.name}: ${fc.count}")
                }
            }
            appendLine()
            appendLine("[Per-Book File Hashes (${state.books.size})]")
            if (state.books.isEmpty()) {
                appendLine("  (none)")
            } else {
                state.books.forEach { book ->
                    appendLine("  - [${book.format.name}] ${book.title} | hash=${book.fileHash}")
                }
            }
            appendLine()
            appendLine("[TextToSpeech Engines (${state.tts.engines.size})]")
            state.tts.engines.forEach { engine ->
                val def = if (engine.isDefault) " (default)" else ""
                appendLine("  - ${engine.label} [${engine.packageName}]$def")
            }
            appendLine("[TextToSpeech Voices (${state.tts.voices.size})]")
            state.tts.voices.forEach { voice ->
                appendLine("  - ${voice.languageTag} | ${voice.name} | network=${voice.networkRequired}")
            }
            appendLine()
            appendLine("[Last ${state.logLines.size} Log Lines]")
            state.logLines.forEach { line ->
                appendLine(line)
            }
        }
    }

    fun onReportCopied() {
        logger.i("Diagnostics", "Copied diagnostics report to clipboard")
    }

    private fun inspectTts() {
        runCatching {
            textToSpeech = TextToSpeech(appContext) { status ->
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

                    ttsState.value = TtsInspectionState(
                        isLoading = false,
                        engines = engines,
                        voices = voices,
                        initStatusCode = status
                    )
                    logger.i("TTS", "Inspected ${engines.size} engines and ${voices.size} voices")
                } else {
                    ttsState.value = TtsInspectionState(
                        isLoading = false,
                        initStatusCode = status
                    )
                    logger.w("TTS", "TextToSpeech init returned status=$status")
                }
            }
        }.onFailure { err ->
            ttsState.value = TtsInspectionState(isLoading = false)
            logger.w("TTS", "Unable to initialize TextToSpeech: ${err.message}")
        }
    }

    private fun resolveAllFilesAccessTier(): AllFilesAccessTier =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                AllFilesAccessTier.GRANTED
            } else {
                AllFilesAccessTier.NOT_GRANTED
            }
        } else {
            AllFilesAccessTier.NOT_APPLICABLE_LEGACY
        }

    override fun onCleared() {
        runCatching { textToSpeech?.shutdown() }
        textToSpeech = null
        super.onCleared()
    }

    class Factory(
        private val appContext: Context,
        private val libraryRepository: LibraryRepository,
        private val logger: RingBufferLogger,
        private val scanStatsTracker: ScanStatsTracker
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DiagnosticsViewModel(
                appContext = appContext.applicationContext,
                libraryRepository = libraryRepository,
                logger = logger,
                scanStatsTracker = scanStatsTracker
            ) as T
        }
    }
}
