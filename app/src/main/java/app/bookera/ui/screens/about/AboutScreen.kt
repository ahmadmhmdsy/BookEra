package app.bookera.ui.screens.about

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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.bookera.ui.components.CopyCrashReportButton
import app.bookera.ui.theme.JetBrainsMonoFontFamily
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.BuildConfig
import app.bookera.R
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class OpenSourceLibraryEntry(
    val name: String,
    val coordinate: String,
    val licenseRes: Int
)

internal val aboutLibraries = listOf(
    OpenSourceLibraryEntry(
        name = "Kotlin Standard Library",
        coordinate = "org.jetbrains.kotlin · 2.4.21",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "Kotlinx Coroutines",
        coordinate = "org.jetbrains.kotlinx:kotlinx-coroutines-android · 1.10.2",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "Kotlinx Serialization",
        coordinate = "org.jetbrains.kotlinx:kotlinx-serialization-json · 1.8.0",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "Jetpack Compose & Material 3",
        coordinate = "androidx.compose (BOM 2024.09.00)",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "AndroidX Core KTX",
        coordinate = "androidx.core:core-ktx · 1.18.0",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "AndroidX Activity & AppCompat",
        coordinate = "androidx.activity:activity-compose · 1.10.1 / appcompat · 1.7.0",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "AndroidX Lifecycle & Navigation",
        coordinate = "androidx.lifecycle · 2.8.7 / navigation-compose · 2.8.9",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "AndroidX Room",
        coordinate = "androidx.room:room-runtime · 2.7.0",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "AndroidX DataStore",
        coordinate = "androidx.datastore:datastore-preferences · 1.1.7",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "AndroidX Paging 3",
        coordinate = "androidx.paging:paging-compose · 3.3.6",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "Coil Compose",
        coordinate = "io.coil-kt:coil-compose · 2.7.0",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "PdfiumAndroid",
        coordinate = "io.legere:pdfiumandroid · 2.0.3",
        licenseRes = R.string.about_license_apache2
    ),
    OpenSourceLibraryEntry(
        name = "PDFium",
        coordinate = "PDFium native library, bundled with PdfiumAndroid",
        licenseRes = R.string.about_license_bsd3
    ),
    OpenSourceLibraryEntry(
        name = "Readium Kotlin toolkit",
        coordinate = "org.readium.kotlin-toolkit:readium-shared / streamer / navigator · 3.4.0",
        licenseRes = R.string.about_license_bsd3
    ),
    OpenSourceLibraryEntry(
        name = "Desugar JDK Libraries",
        coordinate = "com.android.tools:desugar_jdk_libs · 2.1.5",
        licenseRes = R.string.about_license_gpl2_classpath
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onNavigateBack: () -> Unit,
    readCrashReport: suspend () -> String? = { null },
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val context = LocalContext.current
    val licenseUnavailable = stringResource(R.string.about_license_unavailable)
    var showGplDialog by remember { mutableStateOf(false) }
    val crashReport by produceState<String?>(null) { value = readCrashReport() }
    var gplText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(showGplDialog) {
        if (showGplDialog && gplText == null) {
            gplText = withContext(Dispatchers.IO) {
                try {
                    context.assets.open("gpl-3.0.txt")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                } catch (_: IOException) {
                    licenseUnavailable
                }
            }
        }
    }

    if (showGplDialog) {
        AlertDialog(
            onDismissRequest = { showGplDialog = false },
            modifier = Modifier.testTag("about_gpl_dialog"),
            title = { Text(stringResource(R.string.about_gpl_dialog_title)) },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    val text = gplText
                    if (text == null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 12.dp)
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.about_gpl_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = tokens.onSurface,
                            modifier = Modifier.testTag("about_gpl_full_text")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showGplDialog = false },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("about_gpl_close_button")
                ) {
                    Text(stringResource(R.string.about_gpl_close))
                }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.about_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = tokens.onTopBarContainer
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("about_back_button")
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
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = tokens.primaryContainer,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                                        contentDescription = null,
                                        tint = tokens.onPrimaryContainer
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = tokens.onSurface
                                )
                                Text(
                                    text = stringResource(
                                        R.string.about_version_detail,
                                        BuildConfig.VERSION_NAME,
                                        BuildConfig.VERSION_CODE
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tokens.primary,
                                    modifier = Modifier.testTag("about_version_text")
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.about_tagline),
                            style = MaterialTheme.typography.bodyLarge,
                            color = tokens.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = null,
                                tint = tokens.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.about_pledge_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.about_pledge_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("about_crash_report_card")
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.BugReport,
                                contentDescription = null,
                                tint = tokens.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.crash_report_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        val report = crashReport
                        Text(
                            text = stringResource(
                                if (report == null) R.string.crash_report_none
                                else R.string.crash_report_body
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                        if (report != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            CopyCrashReportButton(report)
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("about_gplv3_card")
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Gavel,
                                contentDescription = null,
                                tint = tokens.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.about_license_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.about_license_notice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { showGplDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("about_view_gpl_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = tokens.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.about_view_gpl_button),
                                color = tokens.primary
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("about_libraries_card")
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Code,
                                contentDescription = null,
                                tint = tokens.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.about_libraries_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.about_libraries_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        aboutLibraries.forEachIndexed { index, lib ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = tokens.outline.copy(alpha = 0.3f),
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = lib.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = tokens.onSurface
                                )
                                Text(
                                    text = lib.coordinate,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = tokens.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(lib.licenseRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tokens.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
