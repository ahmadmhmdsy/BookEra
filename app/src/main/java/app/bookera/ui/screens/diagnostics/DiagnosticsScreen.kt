package app.bookera.ui.screens.diagnostics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bookera.ui.theme.JetBrainsMonoFontFamily
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    viewModel: DiagnosticsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.diagnostics_report_copied)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.diagnostics_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = tokens.onTopBarContainer
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("diagnostics_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                            tint = tokens.onTopBarContainer
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(viewModel.formatReport()))
                            viewModel.onReportCopied()
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(copiedMessage)
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("diagnostics_copy_action")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.diagnostics_copy_report),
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
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Button(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(viewModel.formatReport()))
                        viewModel.onReportCopied()
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(copiedMessage)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.primary,
                        contentColor = tokens.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("diagnostics_copy_report_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.diagnostics_copy_report))
                }

                DiagnosticsCard(title = stringResource(R.string.diagnostics_section_app)) {
                    KeyValueRow(
                        label = stringResource(R.string.diagnostics_app_version),
                        value = "${uiState.appVersionName} (${uiState.appVersionCode})"
                    )
                    KeyValueRow(
                        label = stringResource(R.string.diagnostics_package_id),
                        value = uiState.applicationId
                    )
                    KeyValueRow(
                        label = stringResource(R.string.diagnostics_android_version),
                        value = "${uiState.androidRelease} (API ${uiState.androidSdk})"
                    )
                }

                DiagnosticsCard(title = stringResource(R.string.diagnostics_section_storage)) {
                    val tierText = when (uiState.allFilesAccessTier) {
                        AllFilesAccessTier.GRANTED -> stringResource(R.string.diagnostics_all_files_granted)
                        AllFilesAccessTier.NOT_GRANTED -> stringResource(R.string.diagnostics_all_files_not_granted)
                        AllFilesAccessTier.NOT_APPLICABLE_LEGACY -> stringResource(R.string.diagnostics_all_files_legacy)
                    }
                    KeyValueRow(
                        label = stringResource(R.string.diagnostics_all_files_access),
                        value = tierText
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(
                            R.string.diagnostics_saf_folders_count,
                            uiState.watchedFolders.size
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.onSurface
                    )
                    if (uiState.watchedFolders.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diagnostics_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                    } else {
                        uiState.watchedFolders.forEach { folder ->
                            Text(
                                text = "${folder.displayName} (${folder.bookCount}) — ${folder.treeUri}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = tokens.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }

                DiagnosticsCard(title = stringResource(R.string.diagnostics_section_scan)) {
                    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }
                    val scanTimeText = uiState.scanStats.lastScanAtMs?.let {
                        dateFormat.format(Date(it))
                    } ?: stringResource(R.string.diagnostics_never)
                    val durationText = uiState.scanStats.lastScanDurationMs?.let {
                        stringResource(R.string.diagnostics_duration_ms, it)
                    } ?: "—"

                    KeyValueRow(
                        label = stringResource(R.string.diagnostics_last_scan_time),
                        value = scanTimeText
                    )
                    KeyValueRow(
                        label = stringResource(R.string.diagnostics_last_scan_duration),
                        value = durationText
                    )
                }

                DiagnosticsCard(title = stringResource(R.string.diagnostics_section_formats)) {
                    if (uiState.formatCounts.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diagnostics_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                    } else {
                        uiState.formatCounts.forEach { fc ->
                            KeyValueRow(label = fc.format.name, value = fc.count.toString())
                        }
                    }
                }

                DiagnosticsCard(
                    title = stringResource(R.string.diagnostics_section_hashes, uiState.books.size)
                ) {
                    if (uiState.books.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diagnostics_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                    } else {
                        uiState.books.forEachIndexed { index, book ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = tokens.outline.copy(alpha = 0.3f),
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )
                            }
                            Text(
                                text = "[${book.format.name}] ${book.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurface
                            )
                            Text(
                                text = book.fileHash,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = tokens.onSurfaceVariant
                            )
                        }
                    }
                }

                DiagnosticsCard(title = stringResource(R.string.diagnostics_section_tts)) {
                    if (uiState.tts.isLoading) {
                        Text(
                            text = stringResource(R.string.diagnostics_tts_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = stringResource(
                                R.string.diagnostics_tts_engines_count,
                                uiState.tts.engines.size
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.onSurface
                        )
                        if (uiState.tts.engines.isEmpty()) {
                            Text(
                                text = stringResource(R.string.diagnostics_none),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurfaceVariant
                            )
                        } else {
                            uiState.tts.engines.forEach { engine ->
                                val suffix = if (engine.isDefault) " *" else ""
                                Text(
                                    text = "${engine.label} (${engine.packageName})$suffix",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = tokens.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = stringResource(
                                R.string.diagnostics_tts_voices_count,
                                uiState.tts.voices.size
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.onSurface
                        )
                        if (uiState.tts.voices.isEmpty()) {
                            Text(
                                text = stringResource(R.string.diagnostics_none),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurfaceVariant
                            )
                        } else {
                            uiState.tts.voices.forEach { voice ->
                                Text(
                                    text = "${voice.languageTag} • ${voice.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = tokens.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }

                DiagnosticsCard(
                    title = stringResource(R.string.diagnostics_section_logs, uiState.logLines.size)
                ) {
                    if (uiState.logLines.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diagnostics_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                    } else {
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                uiState.logLines.forEach { line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = tokens.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsCard(
    title: String,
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = JetBrainsMonoFontFamily,
            color = tokens.onSurface
        )
    }
}
