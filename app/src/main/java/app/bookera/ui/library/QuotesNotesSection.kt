package app.bookera.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.ui.screens.reader.toDisplayColor
import app.bookera.ui.theme.LocalAppThemeTokens
import com.example.R
import java.text.DateFormat
import java.util.Date

@Composable
fun QuotesNotesSectionContent(
    pagedAnnotations: LazyPagingItems<BookAnnotation>,
    selectedKind: AnnotationKind?,
    selectedColor: AnnotationColorKey?,
    hasSearchQuery: Boolean,
    onSelectKind: (AnnotationKind?) -> Unit,
    onSelectColor: (AnnotationColorKey?) -> Unit,
    onOpenAnnotation: (BookAnnotation) -> Unit,
    onShareAnnotation: (BookAnnotation) -> Unit,
    onShareAll: () -> Unit,
    onDeleteAnnotation: (Long) -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnnotationKind.entries.forEach { kind ->
                val selected = selectedKind == kind
                FilterChip(
                    selected = selected,
                    onClick = { onSelectKind(kind) },
                    label = {
                        Text(
                            text = when (kind) {
                                AnnotationKind.HIGHLIGHT -> stringResource(R.string.annotation_kind_highlights)
                                AnnotationKind.NOTE -> stringResource(R.string.annotation_kind_notes)
                                AnnotationKind.BOOKMARK -> stringResource(R.string.annotation_kind_bookmarks)
                            }
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tokens.primaryContainer,
                        selectedLabelColor = tokens.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("filter_kind_${kind.name.lowercase()}")
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            AnnotationColorKey.entries.forEach { colorKey ->
                val selected = selectedColor == colorKey
                FilterChip(
                    selected = selected,
                    onClick = { onSelectColor(colorKey) },
                    label = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(colorKey.toDisplayColor())
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tokens.primaryContainer
                    ),
                    modifier = Modifier.testTag("filter_color_${colorKey.name.lowercase()}")
                )
            }

            if (pagedAnnotations.itemCount > 0) {
                OutlinedButton(
                    onClick = onShareAll,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("quotes_share_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.annotation_share_all))
                }
            }
        }

        val isLoadingInitial = pagedAnnotations.loadState.refresh is LoadState.Loading
        if (!isLoadingInitial && pagedAnnotations.itemCount == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                SectionEmptyState(
                    section = LibrarySection.QUOTES_AND_NOTES,
                    drillDown = LibraryDrillDown.None,
                    isScopedMode = false,
                    hasActiveFilters = hasSearchQuery || selectedKind != null || selectedColor != null,
                    onClearFilters = {
                        if (selectedKind != null) onSelectKind(selectedKind)
                        if (selectedColor != null) onSelectColor(selectedColor)
                        onClearFilters()
                    }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .testTag("quotes_notes_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    count = pagedAnnotations.itemCount,
                    key = pagedAnnotations.itemKey { it.id }
                ) { index ->
                    val annotation = pagedAnnotations[index]
                    if (annotation != null) {
                        val previousBookHash = if (index > 0) {
                            pagedAnnotations.peek(index - 1)?.fileHash
                        } else {
                            null
                        }
                        val showBookHeader = index == 0 || previousBookHash != annotation.fileHash
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (showBookHeader) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = if (index == 0) 0.dp else 8.dp, bottom = 2.dp)
                                        .testTag("annotation_book_header_${annotation.fileHash}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Book,
                                        contentDescription = null,
                                        tint = tokens.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = annotation.bookTitleSnapshot,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = tokens.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            AnnotationItemCard(
                                annotation = annotation,
                                onClick = { onOpenAnnotation(annotation) },
                                onShare = { onShareAnnotation(annotation) },
                                onDelete = { onDeleteAnnotation(annotation.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnnotationItemCard(
    annotation: BookAnnotation,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val accentColor = annotation.colorKey.toDisplayColor()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tokens.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("annotation_card_${annotation.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accentColor)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = when (annotation.kind) {
                            AnnotationKind.HIGHLIGHT -> Icons.Outlined.FormatQuote
                            AnnotationKind.NOTE -> Icons.Outlined.NoteAlt
                            AnnotationKind.BOOKMARK -> Icons.Outlined.BookmarkBorder
                        },
                        contentDescription = null,
                        tint = tokens.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(annotation.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (annotation.isOrphaned) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.testTag("annotation_orphaned_${annotation.id}")
                        ) {
                            Text(
                                text = stringResource(R.string.annotation_orphaned_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (!annotation.quotedText.isNullOrBlank()) {
                    Text(
                        text = annotation.quotedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.onSurface,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!annotation.noteText.isNullOrBlank()) {
                    Text(
                        text = annotation.noteText,
                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                        color = tokens.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onShare,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("share_annotation_${annotation.id}")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = stringResource(R.string.annotation_share_quote),
                    tint = tokens.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("delete_annotation_${annotation.id}")
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.annotation_delete),
                    tint = tokens.onSurfaceVariant
                )
            }
        }
    }
}
