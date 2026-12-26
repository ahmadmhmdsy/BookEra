package app.bookera.ui.screens.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.core.contracts.LayoutKind
import app.bookera.ui.theme.LocalAppThemeTokens
import kotlin.math.roundToInt

@Composable
internal fun ReaderBottomNavBar(
    bookTitle: String,
    readyState: ReaderContentState.Ready,
    onScrubProgress: (Float) -> Unit,
    onSelectPage: (Int) -> Unit,
    onRequestThumbnail: (Int) -> Unit,
    onOpenPageGrid: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val totalPercent = (readyState.totalProgression * 100.0).roundToInt().coerceIn(0, 100)
    val remoteProgress = readyState.totalProgression.toFloat().coerceIn(0f, 1f)
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragValue by remember(remoteProgress) { mutableFloatStateOf(remoteProgress) }
    val displaySliderValue = if (isDraggingSlider) sliderDragValue else remoteProgress

    Surface(
        color = tokens.surface.copy(alpha = 0.96f),
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_bottom_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = readyState.unitTitle?.takeIf { it.isNotBlank() } ?: bookTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_chapter_title")
                )
                Text(
                    text = stringResource(R.string.reader_total_percent, totalPercent),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.primary,
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .testTag("reader_total_percent")
                )
            }

            if (readyState.layoutKind == LayoutKind.PAGED && readyState.totalUnits > 0) {
                PagedThumbnailStrip(
                    totalUnits = readyState.totalUnits,
                    currentUnitIndex = readyState.currentUnitIndex,
                    isRtl = readyState.isRtlPageTurn,
                    thumbnails = readyState.pagedThumbnails,
                    onRequestThumbnail = onRequestThumbnail,
                    onSelectPage = onSelectPage
                )
            }

            val sliderDir = if (readyState.isRtlPageTurn) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides sliderDir) {
                Slider(
                    value = displaySliderValue,
                    onValueChange = { next ->
                        isDraggingSlider = true
                        sliderDragValue = next
                    },
                    onValueChangeFinished = {
                        val target = sliderDragValue
                        isDraggingSlider = false
                        onScrubProgress(target)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reader_progress_slider")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val pagedSlot = if (readyState.layoutKind == LayoutKind.PAGED) {
                    readyState.pageSlots.indexOf(readyState.currentUnitIndex, readyState.currentHalf)
                } else {
                    0
                }
                val canGoPrev = if (readyState.layoutKind == LayoutKind.PAGED) {
                    pagedSlot > 0
                } else {
                    readyState.currentPageInUnit > 0 || readyState.currentUnitIndex > 0
                }
                val canGoNext = if (readyState.layoutKind == LayoutKind.PAGED) {
                    pagedSlot < readyState.pageSlots.count - 1
                } else {
                    readyState.currentPageInUnit < readyState.totalPagesInUnit - 1 ||
                        readyState.currentUnitIndex < readyState.totalUnits - 1
                }

                IconButton(
                    onClick = if (readyState.isRtlPageTurn) onNext else onPrevious,
                    enabled = if (readyState.isRtlPageTurn) canGoNext else canGoPrev,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_prev_unit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(
                            if (readyState.isRtlPageTurn) R.string.reader_next else R.string.reader_previous
                        ),
                        tint = tokens.primary
                    )
                }

                val counterText = if (readyState.layoutKind == LayoutKind.PAGED) {
                    stringResource(
                        R.string.reader_page_counter,
                        readyState.currentUnitIndex + 1,
                        readyState.totalUnits
                    )
                } else {
                    stringResource(
                        R.string.reader_page_in_chapter,
                        readyState.currentPageInUnit + 1,
                        readyState.totalPagesInUnit.coerceAtLeast(1)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = counterText,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.onSurfaceVariant,
                        modifier = Modifier.testTag("reader_unit_counter")
                    )
                    if (readyState.layoutKind == LayoutKind.PAGED) {
                        IconButton(
                            onClick = onOpenPageGrid,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_page_grid_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.GridView,
                                contentDescription = stringResource(R.string.reader_page_grid),
                                tint = tokens.primary
                            )
                        }
                    }
                }

                IconButton(
                    onClick = if (readyState.isRtlPageTurn) onPrevious else onNext,
                    enabled = if (readyState.isRtlPageTurn) canGoPrev else canGoNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_next_unit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(
                            if (readyState.isRtlPageTurn) R.string.reader_previous else R.string.reader_next
                        ),
                        tint = tokens.primary
                    )
                }
            }
        }
    }
}
