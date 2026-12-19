package app.bookera.ui.screens.storage

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.LibraryScanCoordinator
import app.bookera.data.scan.StorageAccessHelper
import app.bookera.domain.model.StorageAccessTier
import app.bookera.ui.theme.LocalAppThemeTokens
import com.example.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllFilesAccessScreen(
    settingsRepository: SettingsRepository,
    scanCoordinator: LibraryScanCoordinator,
    onGrantedAndDone: () -> Unit,
    onDeclineToScoped: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            coroutineScope.launch {
                settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
                scanCoordinator.triggerManualScan("tier_a_legacy_granted")
                onGrantedAndDone()
            }
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && StorageAccessHelper.hasAllFilesAccess(context)) {
                coroutineScope.launch {
                    settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
                    scanCoordinator.triggerManualScan("tier_a_granted")
                    onGrantedAndDone()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.all_files_explanation_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = tokens.onTopBarContainer
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("all_files_back_button")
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
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = tokens.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = tokens.onPrimaryContainer,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = stringResource(R.string.all_files_explanation_lead),
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.onPrimaryContainer
                        )
                    }
                }

                ExplanationPointCard(
                    icon = Icons.Outlined.Lock,
                    text = stringResource(R.string.all_files_explanation_point_offline)
                )

                ExplanationPointCard(
                    icon = Icons.Outlined.FilterAlt,
                    text = stringResource(R.string.all_files_explanation_point_skip)
                )

                ExplanationPointCard(
                    icon = Icons.Outlined.SwapHoriz,
                    text = stringResource(R.string.all_files_explanation_point_reversible)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        if (StorageAccessHelper.hasAllFilesAccess(context)) {
                            coroutineScope.launch {
                                settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
                                scanCoordinator.triggerManualScan("tier_a_already_granted")
                                onGrantedAndDone()
                            }
                        } else if (StorageAccessHelper.requiresManageAllFilesPermission()) {
                            context.startActivity(
                                StorageAccessHelper.buildManageAllFilesSettingsIntent(context)
                            )
                        } else {
                            legacyPermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.primary,
                        contentColor = tokens.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("all_files_continue_button")
                ) {
                    Text(
                        text = if (StorageAccessHelper.requiresManageAllFilesPermission()) {
                            stringResource(R.string.all_files_explanation_continue)
                        } else {
                            stringResource(R.string.all_files_explanation_grant_legacy)
                        }
                    )
                }

                OutlinedButton(
                    onClick = {
                        coroutineScope.launch {
                            settingsRepository.setStorageAccessTier(StorageAccessTier.SCOPED_SAF)
                            onDeclineToScoped()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("all_files_decline_saf_button")
                ) {
                    Text(
                        text = stringResource(R.string.all_files_explanation_decline_saf),
                        color = tokens.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ExplanationPointCard(
    icon: ImageVector,
    text: String
) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tokens.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurface
            )
        }
    }
}
