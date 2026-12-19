package app.bookera.ui.screens.settings

import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.bookera.data.backup.BackupExportResult
import app.bookera.data.backup.BackupImportResult
import app.bookera.data.backup.BackupManager
import app.bookera.data.backup.BackupPreviewSummary
import app.bookera.data.backup.UnsupportedBackupSchemaException
import app.bookera.data.debug.MoveTestFileResult
import app.bookera.data.debug.SeedLibraryResult
import app.bookera.data.debug.TestLibrarySeeder
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.LibraryScanCoordinator
import app.bookera.domain.model.AppLanguage
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.ShellThemePreset
import app.bookera.domain.model.StorageAccessTier
import app.bookera.domain.model.WatchedFolder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DeveloperFeedback {
    data class SeedSuccess(val count: Int, val folderDisplayPath: String) : DeveloperFeedback
    data class SeedError(val message: String) : DeveloperFeedback
    data class MoveSuccess(val destinationPath: String) : DeveloperFeedback
    data object MoveSourceNotFound : DeveloperFeedback
    data class MoveError(val message: String) : DeveloperFeedback
}

sealed interface BackupFeedback {
    data class ExportSuccess(val result: BackupExportResult) : BackupFeedback
    data class ExportError(val message: String) : BackupFeedback
    data class ImportPreviewInvalidSchema(val foundVersion: Int) : BackupFeedback
    data class ImportPreviewError(val message: String) : BackupFeedback
    data class ImportSuccess(val result: BackupImportResult) : BackupFeedback
    data class ImportError(val message: String) : BackupFeedback
}

data class PendingBackupPreview(
    val uri: Uri,
    val summary: BackupPreviewSummary
)

data class SettingsUiState(
    val selectedLanguage: AppLanguage = AppLanguage.SYSTEM,
    val selectedThemePreset: ShellThemePreset = ShellThemePreset.CLASSIC_TEAL_WARM_PAPER,
    val storageAccessTier: StorageAccessTier = StorageAccessTier.UNSET,
    val watchedFolders: List<WatchedFolder> = emptyList(),
    val excludedFolders: List<String> = emptySet<String>().toList(),
    val isDeveloperActionRunning: Boolean = false,
    val isBackupBusy: Boolean = false,
    val pendingBackupPreview: PendingBackupPreview? = null
)

private data class BackupUiTransientState(
    val isBackupBusy: Boolean = false,
    val pendingPreview: PendingBackupPreview? = null
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    libraryRepository: LibraryRepository,
    private val scanCoordinator: LibraryScanCoordinator,
    private val testLibrarySeeder: TestLibrarySeeder? = null,
    private val backupManager: BackupManager? = null
) : ViewModel() {

    private val currentLanguage = MutableStateFlow(readCurrentAppLanguage())
    private val developerBusy = MutableStateFlow(false)
    private val backupTransient = MutableStateFlow(BackupUiTransientState())
    private val _developerFeedback = MutableSharedFlow<DeveloperFeedback>()
    val developerFeedback: SharedFlow<DeveloperFeedback> = _developerFeedback.asSharedFlow()
    private val _backupFeedback = MutableSharedFlow<BackupFeedback>()
    val backupFeedback: SharedFlow<BackupFeedback> = _backupFeedback.asSharedFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        currentLanguage,
        settingsRepository.settings,
        libraryRepository.observeWatchedFolders(),
        developerBusy,
        backupTransient
    ) { language, appSettings: AppSettings, folders, isBusy, backupState ->
        SettingsUiState(
            selectedLanguage = language,
            selectedThemePreset = appSettings.shellThemePreset,
            storageAccessTier = appSettings.storageAccessTier,
            watchedFolders = folders,
            excludedFolders = appSettings.excludedFolders.sorted(),
            isDeveloperActionRunning = isBusy,
            isBackupBusy = backupState.isBackupBusy,
            pendingBackupPreview = backupState.pendingPreview
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(selectedLanguage = currentLanguage.value)
    )

    fun selectLanguage(language: AppLanguage) {
        currentLanguage.value = language
        viewModelScope.launch {
            settingsRepository.setLanguage(language)
        }
        val localeList = when (language) {
            AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
            AppLanguage.ENGLISH -> LocaleListCompat.forLanguageTags("en")
            AppLanguage.ARABIC -> LocaleListCompat.forLanguageTags("ar")
        }
        AppCompatDelegate.setApplicationLocales(localeList)
    }

    fun selectThemePreset(preset: ShellThemePreset) {
        viewModelScope.launch {
            settingsRepository.setShellThemePreset(preset)
        }
    }

    fun selectStorageTier(tier: StorageAccessTier) {
        viewModelScope.launch {
            settingsRepository.setStorageAccessTier(tier)
            scanCoordinator.triggerManualScan("settings_tier_switch")
        }
    }

    fun onSafFolderPicked(treeUri: Uri) {
        viewModelScope.launch {
            scanCoordinator.addSafFolder(treeUri)
        }
    }

    fun removeSafFolder(treeUri: String) {
        viewModelScope.launch {
            scanCoordinator.removeSafFolder(treeUri)
        }
    }

    fun onStandaloneFilesPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            scanCoordinator.addStandaloneDocuments(uris)
        }
    }

    fun addExcludedFolder(path: String) {
        if (path.isBlank()) return
        viewModelScope.launch {
            settingsRepository.addExcludedFolder(path)
            scanCoordinator.triggerManualScan("settings_exclude_added")
        }
    }

    fun removeExcludedFolder(path: String) {
        viewModelScope.launch {
            settingsRepository.removeExcludedFolder(path)
            scanCoordinator.triggerManualScan("settings_exclude_removed")
        }
    }

    fun scanNow() {
        scanCoordinator.triggerManualScan("settings_manual")
    }

    fun seedTestLibrary() {
        val seeder = testLibrarySeeder ?: return
        if (developerBusy.value) return
        viewModelScope.launch {
            developerBusy.value = true
            try {
                when (val result = seeder.seedTestLibrary()) {
                    is SeedLibraryResult.Success -> {
                        scanCoordinator.triggerManualScan("developer_seed")
                        _developerFeedback.emit(
                            DeveloperFeedback.SeedSuccess(result.count, result.folderDisplayPath)
                        )
                    }
                    is SeedLibraryResult.Error -> _developerFeedback.emit(
                        DeveloperFeedback.SeedError(result.message)
                    )
                }
            } finally {
                developerBusy.value = false
            }
        }
    }

    fun moveTestFile() {
        val seeder = testLibrarySeeder ?: return
        if (developerBusy.value) return
        viewModelScope.launch {
            developerBusy.value = true
            try {
                when (val result = seeder.moveEnglishTestFile()) {
                    is MoveTestFileResult.Moved -> {
                        scanCoordinator.triggerManualScan("developer_move")
                        _developerFeedback.emit(
                            DeveloperFeedback.MoveSuccess(result.destinationPath)
                        )
                    }
                    MoveTestFileResult.SourceNotFound -> _developerFeedback.emit(
                        DeveloperFeedback.MoveSourceNotFound
                    )
                    is MoveTestFileResult.Error -> _developerFeedback.emit(
                        DeveloperFeedback.MoveError(result.message)
                    )
                }
            } finally {
                developerBusy.value = false
            }
        }
    }

    fun suggestedBackupFilename(): String = BackupManager.defaultBackupFileName()

    fun exportBackup(uri: Uri) {
        val manager = backupManager ?: return
        if (backupTransient.value.isBackupBusy) return
        viewModelScope.launch {
            backupTransient.value = backupTransient.value.copy(isBackupBusy = true)
            try {
                manager.exportToUri(uri).fold(
                    onSuccess = { result ->
                        _backupFeedback.emit(BackupFeedback.ExportSuccess(result))
                    },
                    onFailure = { err ->
                        _backupFeedback.emit(
                            BackupFeedback.ExportError(err.localizedMessage ?: err.javaClass.simpleName)
                        )
                    }
                )
            } finally {
                backupTransient.value = backupTransient.value.copy(isBackupBusy = false)
            }
        }
    }

    fun inspectBackupForImport(uri: Uri) {
        val manager = backupManager ?: return
        if (backupTransient.value.isBackupBusy) return
        viewModelScope.launch {
            backupTransient.value = backupTransient.value.copy(isBackupBusy = true)
            try {
                manager.inspectBackup(uri).fold(
                    onSuccess = { summary ->
                        backupTransient.value = BackupUiTransientState(
                            isBackupBusy = false,
                            pendingPreview = PendingBackupPreview(uri = uri, summary = summary)
                        )
                    },
                    onFailure = { err ->
                        backupTransient.value = backupTransient.value.copy(isBackupBusy = false)
                        if (err is UnsupportedBackupSchemaException) {
                            _backupFeedback.emit(BackupFeedback.ImportPreviewInvalidSchema(err.foundVersion))
                        } else {
                            _backupFeedback.emit(
                                BackupFeedback.ImportPreviewError(
                                    err.localizedMessage ?: err.javaClass.simpleName
                                )
                            )
                        }
                    }
                )
            } finally {
                if (backupTransient.value.isBackupBusy) {
                    backupTransient.value = backupTransient.value.copy(isBackupBusy = false)
                }
            }
        }
    }

    fun confirmPendingBackupImport() {
        val manager = backupManager ?: return
        val pending = backupTransient.value.pendingPreview ?: return
        if (backupTransient.value.isBackupBusy) return
        viewModelScope.launch {
            backupTransient.value = BackupUiTransientState(isBackupBusy = true, pendingPreview = null)
            try {
                manager.importFromUri(pending.uri).fold(
                    onSuccess = { result ->
                        val updatedSettings = settingsRepository.settings.first()
                        currentLanguage.value = updatedSettings.language
                        val localeList = when (updatedSettings.language) {
                            AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
                            AppLanguage.ENGLISH -> LocaleListCompat.forLanguageTags("en")
                            AppLanguage.ARABIC -> LocaleListCompat.forLanguageTags("ar")
                        }
                        AppCompatDelegate.setApplicationLocales(localeList)
                        _backupFeedback.emit(BackupFeedback.ImportSuccess(result))
                    },
                    onFailure = { err ->
                        if (err is UnsupportedBackupSchemaException) {
                            _backupFeedback.emit(BackupFeedback.ImportPreviewInvalidSchema(err.foundVersion))
                        } else {
                            _backupFeedback.emit(
                                BackupFeedback.ImportError(err.localizedMessage ?: err.javaClass.simpleName)
                            )
                        }
                    }
                )
            } finally {
                backupTransient.value = backupTransient.value.copy(isBackupBusy = false)
            }
        }
    }

    fun dismissPendingBackupPreview() {
        backupTransient.value = backupTransient.value.copy(pendingPreview = null)
    }

    private fun readCurrentAppLanguage(): AppLanguage {
        val locales = AppCompatDelegate.getApplicationLocales()
        return if (locales.isEmpty) {
            AppLanguage.SYSTEM
        } else {
            AppLanguage.fromTag(locales.toLanguageTags())
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val libraryRepository: LibraryRepository,
        private val scanCoordinator: LibraryScanCoordinator,
        private val testLibrarySeeder: TestLibrarySeeder? = null,
        private val backupManager: BackupManager? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                settingsRepository = settingsRepository,
                libraryRepository = libraryRepository,
                scanCoordinator = scanCoordinator,
                testLibrarySeeder = testLibrarySeeder,
                backupManager = backupManager
            ) as T
        }
    }
}
