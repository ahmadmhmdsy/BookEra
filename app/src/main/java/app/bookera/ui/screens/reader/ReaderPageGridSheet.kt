package app.bookera.ui.screens.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.ui.theme.LocalAppThemeTokens
import kotlinx.coroutines.delay

/** A cell must stay on screen this long before its picture is drawn, so a fast scroll skips pages. */
private const val THUMBNAIL_REQUEST_DELAY_MS = 120L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderPageGridSheet(
    readyState: ReaderContentState.Ready,
    onRequestThumbnail: (Int) -> Unit,
    onSelectPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = tokens.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .navigationBarsPadding()
                .testTag("reader_page_grid_sheet")
        ) {
            Text(
                text = stringResource(R.string.reader_page_grid),
                style = MaterialTheme.typography.titleMedium,
                color = tokens.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            val gridDirection = if (readyState.isRtlPageTurn) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides gridDirection) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 84.dp),
                    state = rememberLazyGridState(
                        initialFirstVisibleItemIndex = readyState.currentUnitIndex
                    ),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("reader_page_grid")
                ) {
                    items(count = readyState.totalUnits, key = { it }) { index ->
                        PageGridCell(
                            index = index,
                            selected = index == readyState.currentUnitIndex,
                            thumbnail = readyState.pagedThumbnails[index],
                            onRequestThumbnail = onRequestThumbnail,
                            onClick = {
                                onDismiss()
                                onSelectPage(index)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PageGridCell(
    index: Int,
    selected: Boolean,
    thumbnail: Bitmap?,
    onRequestThumbnail: (Int) -> Unit,
    onClick: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val isMissing = thumbnail == null
    LaunchedEffect(index, isMissing) {
        if (isMissing) {
            delay(THUMBNAIL_REQUEST_DELAY_MS)
            onRequestThumbnail(index)
        }
    }
    val shape = RoundedCornerShape(6.dp)
    val numberColor = if (selected) tokens.primary else tokens.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(shape)
            .selectable(selected = selected, onClick = onClick)
            .testTag("reader_page_grid_cell_$index")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.7f)
                .clip(shape)
                .background(tokens.surfaceVariant.copy(alpha = 0.55f))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) tokens.primary else tokens.outline.copy(alpha = 0.45f),
                    shape = shape
                )
        ) {
            if (thumbnail != null) {
                Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = stringResource(R.string.reader_thumbnail_strip_desc, index + 1),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = numberColor
        )
    }
}
