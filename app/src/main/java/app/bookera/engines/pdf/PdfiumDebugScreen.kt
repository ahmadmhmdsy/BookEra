package app.bookera.engines.pdf

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.legere.pdfiumandroid.PdfiumCore
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "PdfiumDebugScreen"

data class PdfCharBoxInfo(
    val index: Int,
    val character: Char,
    val bounds: RectF?
)

data class PdfiumDebugSnapshot(
    val sourceLabel: String,
    val pageCount: Int,
    val pageOneWidthPt: Int,
    val pageOneHeightPt: Int,
    val pageOneBitmap: Bitmap,
    val pageOneText: String,
    val firstTenCharBoxes: List<PdfCharBoxInfo>
)

private sealed interface PdfiumDebugUiState {
    data object Loading : PdfiumDebugUiState
    data class Success(val snapshot: PdfiumDebugSnapshot) : PdfiumDebugUiState
    data class Error(val message: String) : PdfiumDebugUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfiumDebugScreen(
    onNavigateBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var reloadNonce by remember { mutableIntStateOf(0) }
    var uiState by remember { mutableStateOf<PdfiumDebugUiState>(PdfiumDebugUiState.Loading) }

    DisposableEffect(uiState) {
        val currentBitmap = (uiState as? PdfiumDebugUiState.Success)?.snapshot?.pageOneBitmap
        onDispose {
            if (currentBitmap != null && !currentBitmap.isRecycled) {
                currentBitmap.recycle()
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("PDFium 2.x Debug Experiment") },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("pdfium_debug_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { reloadNonce++ },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("pdfium_debug_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Reload sample.pdf"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            val targetWidthPx = with(density) {
                (maxWidth.coerceAtMost(600.dp) - 32.dp).coerceAtLeast(120.dp).toPx().roundToInt()
            }

            LaunchedEffect(targetWidthPx, reloadNonce) {
                uiState = PdfiumDebugUiState.Loading
                uiState = runCatching {
                    loadSamplePdfWithPdfium(
                        context = context.applicationContext,
                        screenWidthPx = targetWidthPx
                    )
                }.fold(
                    onSuccess = { PdfiumDebugUiState.Success(it) },
                    onFailure = { err ->
                        Log.e(TAG, "Failed to inspect sample.pdf with PDFium", err)
                        PdfiumDebugUiState.Error(err.message ?: err::class.java.simpleName)
                    }
                )
            }

            when (val state = uiState) {
                PdfiumDebugUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.testTag("pdfium_debug_loading")
                        )
                    }
                }

                is PdfiumDebugUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Error opening Download/BookEra-test/sample.pdf:\n${state.message}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("pdfium_debug_error")
                        )
                    }
                }

                is PdfiumDebugUiState.Success -> {
                    val snapshot = state.snapshot
                    Column(
                        modifier = Modifier
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Document Summary",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Source: ${snapshot.sourceLabel}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "Page count: ${snapshot.pageCount}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.testTag("pdfium_debug_page_count")
                                )
                                Text(
                                    text = "Page 1 size (pt): ${snapshot.pageOneWidthPt} x ${snapshot.pageOneHeightPt} | Bitmap (px): ${snapshot.pageOneBitmap.width} x ${snapshot.pageOneBitmap.height}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Rendered Page 1",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Image(
                                bitmap = snapshot.pageOneBitmap.asImageBitmap(),
                                contentDescription = "Rendered page 1 of sample.pdf",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .testTag("pdfium_debug_bitmap")
                            )
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Page 1 Text",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = snapshot.pageOneText.ifEmpty { "(empty)" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("pdfium_debug_page_text")
                                )
                            }
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "First 10 Character Bounding Boxes",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (snapshot.firstTenCharBoxes.isEmpty()) {
                                    Text(
                                        text = "No characters found on page 1.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                } else {
                                    snapshot.firstTenCharBoxes.forEach { info ->
                                        val displayChar = when (info.character) {
                                            '\n' -> "\\n"
                                            '\r' -> "\\r"
                                            '\t' -> "\\t"
                                            ' ' -> "<space>"
                                            else -> info.character.toString()
                                        }
                                        val boxText = info.bounds?.let { r ->
                                            "l=${"%.2f".format(r.left)}, t=${"%.2f".format(r.top)}, r=${"%.2f".format(r.right)}, b=${"%.2f".format(r.bottom)}"
                                        } ?: "null"
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "[${info.index}] '$displayChar'",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = boxText,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace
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
    }
}

private suspend fun loadSamplePdfWithPdfium(
    context: Context,
    screenWidthPx: Int
): PdfiumDebugSnapshot = withContext(Dispatchers.IO) {
    val (pfd, sourceLabel) = openSamplePdfDescriptor(context)
    val core = PdfiumCore(context)
    pfd.use { descriptor ->
        core.newDocument(descriptor).use { doc ->
            val pageCount = doc.getPageCount()
            check(pageCount > 0) { "sample.pdf has $pageCount pages" }

            val openedPage = doc.openPage(0)
                ?: error("PdfDocument.openPage(0) returned null for sample.pdf")
            openedPage.use { page ->
                val pageWidthPt = page.getPageWidthPoint().coerceAtLeast(1)
                val pageHeightPt = page.getPageHeightPoint().coerceAtLeast(1)
                val targetWidthPx = screenWidthPx.coerceAtLeast(1)
                val targetHeightPx = (pageHeightPt.toFloat() * targetWidthPx.toFloat() / pageWidthPt.toFloat())
                    .roundToInt()
                    .coerceAtLeast(1)

                val bitmap = Bitmap.createBitmap(targetWidthPx, targetHeightPx, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.renderPageBitmap(
                    bitmap = bitmap,
                    startX = 0,
                    startY = 0,
                    drawSizeX = targetWidthPx,
                    drawSizeY = targetHeightPx,
                    renderAnnot = true
                )

                val (pageOneText, charBoxes) = page.openTextPage().use { textPage ->
                    val charCount = textPage.textPageCountChars().coerceAtLeast(0)
                    val fullText = if (charCount > 0) {
                        textPage.textPageGetText(0, charCount).orEmpty()
                    } else {
                        ""
                    }
                    val boxes = (0 until minOf(10, charCount)).map { idx ->
                        PdfCharBoxInfo(
                            index = idx,
                            character = textPage.textPageGetUnicode(idx),
                            bounds = textPage.textPageGetCharBox(idx)
                        )
                    }
                    fullText to boxes
                }

                Log.i(TAG, "Page count: $pageCount")
                Log.i(TAG, "Page 1 text: $pageOneText")
                charBoxes.forEach { info ->
                    Log.i(TAG, "Char[${info.index}]='${info.character}' box=${info.bounds}")
                }

                PdfiumDebugSnapshot(
                    sourceLabel = sourceLabel,
                    pageCount = pageCount,
                    pageOneWidthPt = pageWidthPt,
                    pageOneHeightPt = pageHeightPt,
                    pageOneBitmap = bitmap,
                    pageOneText = pageOneText,
                    firstTenCharBoxes = charBoxes
                )
            }
        }
    }
}

private fun openSamplePdfDescriptor(context: Context): Pair<ParcelFileDescriptor, String> {
    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    val directFile = File(downloadsDir, "BookEra-test/sample.pdf")
    if (directFile.exists() && directFile.canRead()) {
        return ParcelFileDescriptor.open(directFile, ParcelFileDescriptor.MODE_READ_ONLY) to
            directFile.absolutePath
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("sample.pdf", "%BookEra-test%")
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Downloads.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                if (pfd != null) {
                    return pfd to uri.toString()
                }
            }
        }
    }

    error("File not found or unreadable at ${directFile.absolutePath}")
}
