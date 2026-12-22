package app.bookera.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.RuleFolder
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bookera.data.scan.StorageAccessHelper
import app.bookera.debug.startDebugPlaybackService
import app.bookera.domain.model.AppLanguage
import app.bookera.domain.model.ShellThemePreset
import app.bookera.domain.model.StorageAccessTier
import app.bookera.ui.screens.speech.VoicesAndEnginesDialog
import app.bookera.ui.theme.ClassicTealWarmPaperTokens
import app.bookera.ui.theme.JetBrainsMonoFontFamily
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.ui.theme.SlateDarkTokens
import app.bookera.BuildConfig
import app.bookera.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenAllFilesExplanation: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    var hasAllFilesPermission by remember {
        mutableStateOf(StorageAccessHelper.hasAllFilesAccess(context))
    }
    var showExcludeDialog by remember { mutableStateOf(false) }
    var excludePathDraft by remember { mutableStateOf("") }
    var showVoicesAndEngines by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAllFilesPermission = StorageAccessHelper.hasAllFilesAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onSafFolderPicked(treeUri)
        }
    }

    val openFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onStandaloneFilesPicked(uris)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectBackupForImport(uri)
        }
    }

    val fgsStartedMessage = stringResource(R.string.developer_media_fgs_started)
    val startMediaFgsNow: () -> Unit = {
        if (startDebugPlaybackService(context)) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar(fgsStartedMessage)
            }
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        startMediaFgsNow()
    }

    LaunchedEffect(viewModel) {
        viewModel.developerFeedback.collect { feedback ->
            val message = when (feedback) {
                is DeveloperFeedback.SeedSuccess ->
                    resources.getString(
                        R.string.developer_seed_success,
                        feedback.count,
                        feedback.folderDisplayPath
                    )
                is DeveloperFeedback.SeedError ->
                    resources.getString(R.string.developer_seed_error, feedback.message)
                is DeveloperFeedback.MoveSuccess ->
                    resources.getString(R.string.developer_move_success, feedback.destinationPath)
                DeveloperFeedback.MoveSourceNotFound ->
                    resources.getString(R.string.developer_move_not_found)
                is DeveloperFeedback.MoveError ->
                    resources.getString(R.string.developer_move_error, feedback.message)
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.backupFeedback.collect { feedback ->
            val message = when (feedback) {
                is BackupFeedback.ExportSuccess ->
                    resources.getString(
                        R.string.backup_export_success,
                        feedback.result.bookCount,
                        feedback.result.annotationCount,
                        feedback.result.collectionCount
                    )
                is BackupFeedback.ExportError ->
                    resources.getString(R.string.backup_export_error, feedback.message)
                is BackupFeedback.ImportPreviewInvalidSchema ->
                    resources.getString(
                        R.string.backup_error_unsupported_schema,
                        feedback.foundVersion
                    )
                is BackupFeedback.ImportPreviewError ->
                    resources.getString(R.string.backup_import_error, feedback.message)
                is BackupFeedback.ImportSuccess -> {
                    val result = feedback.result
                    if (result.partial) {
                        val parts = result.failedParts.map { part ->
                            when (part) {
                                "fonts" -> resources.getString(R.string.backup_import_part_fonts)
                                "settings" -> resources.getString(R.string.backup_import_part_settings)
                                else -> part
                            }
                        }.ifEmpty {
                            listOf(resources.getString(R.string.backup_import_part_other))
                        }.joinToString(", ")
                        resources.getString(R.string.backup_import_partial, parts)
                    } else {
                        resources.getString(
                            R.string.backup_import_success,
                            result.booksUpdated,
                            result.progressApplied,
                            result.annotationsAdded + result.annotationsUpdated,
                            result.collectionsMerged
                        )
                    }
                }
                is BackupFeedback.ImportError ->
                    resources.getString(R.string.backup_import_error, feedback.message)
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    val pendingBackup = uiState.pendingBackupPreview
    if (pendingBackup != null) {
        val summary = pendingBackup.summary
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingBackupPreview() },
            title = { Text(stringResource(R.string.backup_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.backup_preview_meta,
                            summary.exportDate,
                            summary.appVersionName,
                            summary.schemaVersion
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(
                            R.string.backup_preview_counts,
                            summary.bookCount,
                            summary.progressCount,
                            summary.annotationCount,
                            summary.collectionCount,
                            summary.fontCount
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.onSurface
                    )
                    Text(
                        text = stringResource(
                            if (summary.hasSettings) {
                                R.string.backup_preview_settings_yes
                            } else {
                                R.string.backup_preview_settings_no
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.backup_preview_merge_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.primary
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmPendingBackupImport() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("backup_import_confirm_button")
                ) {
                    Text(stringResource(R.string.backup_preview_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissPendingBackupPreview() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("backup_import_dismiss_button")
                ) {
                    Text(stringResource(R.string.settings_storage_cancel))
                }
            }
        )
    }

    if (showExcludeDialog) {
        AlertDialog(
            onDismissRequest = { showExcludeDialog = false },
            title = { Text(stringResource(R.string.settings_storage_exclude_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = excludePathDraft,
                    onValueChange = { excludePathDraft = it },
                    placeholder = {
                        Text(stringResource(R.string.settings_storage_exclude_dialog_hint))
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exclude_folder_path_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.addExcludedFolder(excludePathDraft)
                        excludePathDraft = ""
                        showExcludeDialog = false
                    },
                    modifier = Modifier.testTag("exclude_folder_confirm_button")
                ) {
                    Text(stringResource(R.string.settings_storage_exclude_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExcludeDialog = false }) {
                    Text(stringResource(R.string.settings_storage_cancel))
                }
            }
        )
    }

    if (showVoicesAndEngines) {
        VoicesAndEnginesDialog(onDismiss = { showVoicesAndEngines = false })
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = tokens.onTopBarContainer
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                            tint = tokens.onTopBarContainer
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = tokens.topBarContainer,
                    titleContentColor = tokens.onTopBarContainer,
                    navigationIconContentColor = tokens.onTopBarContainer
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.background)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                SettingsSectionCard(
                    icon = Icons.Outlined.FolderSpecial,
                    title = stringResource(R.string.settings_storage_section),
                    description = stringResource(R.string.settings_storage_description)
                ) {
                    StorageTierOptionRow(
                        label = stringResource(R.string.settings_storage_tier_a),
                        statusText = if (hasAllFilesPermission) {
                            stringResource(R.string.settings_storage_tier_a_status_granted)
                        } else {
                            stringResource(R.string.settings_storage_tier_a_status_needed)
                        },
                        selected = uiState.storageAccessTier == StorageAccessTier.ALL_FILES,
                        testTag = "storage_tier_option_all_files",
                        onClick = {
                            if (hasAllFilesPermission) {
                                viewModel.selectStorageTier(StorageAccessTier.ALL_FILES)
                            } else {
                                onOpenAllFilesExplanation()
                            }
                        }
                    )
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                    StorageTierOptionRow(
                        label = stringResource(R.string.settings_storage_tier_b),
                        statusText = null,
                        selected = uiState.storageAccessTier == StorageAccessTier.SCOPED_SAF,
                        testTag = "storage_tier_option_scoped",
                        onClick = { viewModel.selectStorageTier(StorageAccessTier.SCOPED_SAF) }
                    )

                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))

                    val scanStartedText = stringResource(R.string.settings_storage_scan_started)
                    DeveloperActionRow(
                        icon = Icons.Outlined.Refresh,
                        title = stringResource(R.string.settings_storage_scan_now),
                        subtitle = stringResource(R.string.settings_storage_scan_now_sub),
                        enabled = true,
                        showProgress = false,
                        showChevron = false,
                        testTag = "settings_scan_now_button",
                        onClick = {
                            viewModel.scanNow()
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(scanStartedText)
                            }
                        }
                    )

                    if (uiState.storageAccessTier == StorageAccessTier.ALL_FILES) {
                        HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.settings_storage_excluded_folders,
                                    uiState.excludedFolders.size
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = tokens.onSurface
                            )
                            TextButton(
                                onClick = { showExcludeDialog = true },
                                modifier = Modifier.testTag("settings_add_excluded_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.RuleFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_storage_add_excluded))
                            }
                        }
                        uiState.excludedFolders.forEach { path ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = path,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = tokens.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.removeExcludedFolder(path) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(
                                            R.string.settings_storage_remove_excluded
                                        ),
                                        tint = tokens.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.storageAccessTier != StorageAccessTier.ALL_FILES) {
                        HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                        Spacer(modifier = Modifier.height(10.dp))

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = tokens.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = tokens.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.storage_download_root_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { openFolderLauncher.launch(null) },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_add_saf_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = tokens.primary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.storage_action_add_folder),
                                    color = tokens.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { openFilesLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_open_files_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FileOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = tokens.primary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.storage_action_open_files),
                                    color = tokens.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = stringResource(
                                R.string.settings_storage_watched_folders,
                                uiState.watchedFolders.size
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.onSurface
                        )
                        uiState.watchedFolders.forEach { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = tokens.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.settings_storage_folder_books,
                                            folder.bookCount
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.removeSafFolder(folder.treeUri) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(
                                            R.string.settings_storage_remove_folder
                                        ),
                                        tint = tokens.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSectionCard(
                    icon = Icons.Outlined.Language,
                    title = stringResource(R.string.settings_language_section),
                    description = stringResource(R.string.settings_language_description)
                ) {
                    LanguageOptionRow(
                        label = stringResource(R.string.settings_language_system),
                        selected = uiState.selectedLanguage == AppLanguage.SYSTEM,
                        testTag = "language_option_system",
                        onClick = { viewModel.selectLanguage(AppLanguage.SYSTEM) }
                    )
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                    LanguageOptionRow(
                        label = stringResource(R.string.settings_language_english),
                        selected = uiState.selectedLanguage == AppLanguage.ENGLISH,
                        testTag = "language_option_english",
                        onClick = { viewModel.selectLanguage(AppLanguage.ENGLISH) }
                    )
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                    LanguageOptionRow(
                        label = stringResource(R.string.settings_language_arabic),
                        selected = uiState.selectedLanguage == AppLanguage.ARABIC,
                        testTag = "language_option_arabic",
                        onClick = { viewModel.selectLanguage(AppLanguage.ARABIC) }
                    )
                }

                SettingsSectionCard(
                    icon = Icons.Outlined.Palette,
                    title = stringResource(R.string.settings_appearance_section),
                    description = stringResource(R.string.settings_appearance_description)
                ) {
                    ThemePresetOptionRow(
                        label = stringResource(R.string.theme_preset_classic_teal),
                        swatchPrimary = ClassicTealWarmPaperTokens.topBarContainer,
                        swatchBackground = ClassicTealWarmPaperTokens.background,
                        selected = uiState.selectedThemePreset == ShellThemePreset.CLASSIC_TEAL_WARM_PAPER,
                        testTag = "theme_option_classic_teal",
                        onClick = {
                            viewModel.selectThemePreset(ShellThemePreset.CLASSIC_TEAL_WARM_PAPER)
                        }
                    )
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                    ThemePresetOptionRow(
                        label = stringResource(R.string.theme_preset_slate_dark),
                        swatchPrimary = SlateDarkTokens.topBarContainer,
                        swatchBackground = SlateDarkTokens.background,
                        selected = uiState.selectedThemePreset == ShellThemePreset.SLATE_DARK,
                        testTag = "theme_option_slate_dark",
                        onClick = { viewModel.selectThemePreset(ShellThemePreset.SLATE_DARK) }
                    )
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                    ThemePresetOptionRow(
                        label = stringResource(R.string.theme_preset_system_dynamic),
                        swatchPrimary = tokens.primary,
                        swatchBackground = tokens.surfaceVariant,
                        selected = uiState.selectedThemePreset == ShellThemePreset.SYSTEM_DYNAMIC,
                        testTag = "theme_option_system_dynamic",
                        onClick = { viewModel.selectThemePreset(ShellThemePreset.SYSTEM_DYNAMIC) }
                    )
                }

                SettingsSectionCard(
                    icon = Icons.AutoMirrored.Outlined.VolumeUp,
                    title = stringResource(R.string.settings_read_aloud_section),
                    description = stringResource(R.string.settings_read_aloud_description)
                ) {
                    DeveloperActionRow(
                        icon = Icons.AutoMirrored.Outlined.VolumeUp,
                        title = stringResource(R.string.voices_engines_title),
                        subtitle = stringResource(R.string.settings_voices_engines_sub),
                        enabled = true,
                        showProgress = false,
                        showChevron = true,
                        testTag = "settings_voices_engines_button",
                        onClick = { showVoicesAndEngines = true }
                    )
                }

                SettingsSectionCard(
                    icon = Icons.Outlined.Archive,
                    title = stringResource(R.string.settings_backup_section),
                    description = stringResource(R.string.settings_backup_description)
                ) {
                    DeveloperActionRow(
                        icon = Icons.Outlined.SaveAlt,
                        title = stringResource(R.string.settings_backup_export),
                        subtitle = stringResource(R.string.settings_backup_export_sub),
                        enabled = !uiState.isBackupBusy,
                        showProgress = uiState.isBackupBusy,
                        showChevron = false,
                        testTag = "settings_backup_export",
                        onClick = {
                            exportBackupLauncher.launch(viewModel.suggestedBackupFilename())
                        }
                    )
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                    DeveloperActionRow(
                        icon = Icons.Outlined.Restore,
                        title = stringResource(R.string.settings_backup_import),
                        subtitle = stringResource(R.string.settings_backup_import_sub),
                        enabled = !uiState.isBackupBusy,
                        showProgress = false,
                        showChevron = false,
                        testTag = "settings_backup_import",
                        onClick = {
                            importBackupLauncher.launch(
                                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
                            )
                        }
                    )
                }

                SettingsSectionCard(
                    icon = Icons.Outlined.Info,
                    title = stringResource(R.string.about_title),
                    description = stringResource(R.string.about_tagline)
                ) {
                    DeveloperActionRow(
                        icon = Icons.Outlined.Info,
                        title = stringResource(R.string.about_title),
                        subtitle = stringResource(R.string.settings_about_sub),
                        enabled = true,
                        showProgress = false,
                        showChevron = true,
                        testTag = "settings_about_button",
                        onClick = onOpenAbout
                    )
                }

                if (BuildConfig.DEBUG) {
                    SettingsSectionCard(
                        icon = Icons.Outlined.BugReport,
                        title = stringResource(R.string.settings_developer_section),
                        description = stringResource(R.string.settings_developer_description)
                    ) {
                        DeveloperActionRow(
                            icon = Icons.Outlined.FolderCopy,
                            title = stringResource(R.string.developer_seed_library),
                            subtitle = stringResource(R.string.developer_seed_library_sub),
                            enabled = !uiState.isDeveloperActionRunning,
                            showProgress = uiState.isDeveloperActionRunning,
                            showChevron = false,
                            testTag = "developer_seed_library",
                            onClick = { viewModel.seedTestLibrary() }
                        )
                        HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                        DeveloperActionRow(
                            icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                            title = stringResource(R.string.developer_move_file),
                            subtitle = stringResource(R.string.developer_move_file_sub),
                            enabled = !uiState.isDeveloperActionRunning,
                            showProgress = false,
                            showChevron = false,
                            testTag = "developer_move_test_file",
                            onClick = { viewModel.moveTestFile() }
                        )
                        HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                        DeveloperActionRow(
                            icon = Icons.Outlined.MonitorHeart,
                            title = stringResource(R.string.developer_diagnostics),
                            subtitle = stringResource(R.string.developer_diagnostics_sub),
                            enabled = true,
                            showProgress = false,
                            showChevron = true,
                            testTag = "developer_diagnostics",
                            onClick = onOpenDiagnostics
                        )
                        HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                        DeveloperActionRow(
                            icon = Icons.Outlined.NotificationsActive,
                            title = stringResource(R.string.developer_media_fgs),
                            subtitle = stringResource(R.string.developer_media_fgs_sub),
                            enabled = true,
                            showProgress = false,
                            showChevron = false,
                            testTag = "developer_start_media_fgs",
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    startMediaFgsNow()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageTierOptionRow(
    label: String,
    statusText: String?,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = tokens.primary,
                unselectedColor = tokens.onSurfaceVariant
            )
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.onSurface
            )
            if (statusText != null) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    description: String,
    content: @Composable () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tokens.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tokens.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.onSurface
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun LanguageOptionRow(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = tokens.primary,
                unselectedColor = tokens.onSurfaceVariant
            )
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.onSurface
        )
    }
}

@Composable
private fun ThemePresetOptionRow(
    label: String,
    swatchPrimary: Color,
    swatchBackground: Color,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = tokens.primary,
                unselectedColor = tokens.onSurfaceVariant
            )
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(swatchPrimary)
                    .border(1.dp, tokens.outline, CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(swatchBackground)
                    .border(1.dp, tokens.outline, CircleShape)
            )
        }
    }
}

@Composable
private fun DeveloperActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    showProgress: Boolean,
    showChevron: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant
            )
        }
        if (showProgress) {
            Spacer(modifier = Modifier.width(8.dp))
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = tokens.primary,
                modifier = Modifier.size(20.dp)
            )
        } else if (showChevron) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = tokens.onSurfaceVariant
            )
        }
    }
}
