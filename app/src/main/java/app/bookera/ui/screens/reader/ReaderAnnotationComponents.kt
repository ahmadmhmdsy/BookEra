package app.bookera.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bookera.core.contracts.TocEntry
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.R
import kotlin.math.roundToInt

@Composable
fun FloatingSelectionToolbar(
    hasTranslateApp: Boolean,
    hasDictionaryApp: Boolean,
    onHighlightColor: (AnnotationColorKey) -> Unit,
    onAddNote: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onTranslate: () -> Unit,
    onDictionary: () -> Unit,
    onSearchInBook: () -> Unit,
    onReadAloudFromHere: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tokens.surface,
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
        modifier = modifier
            .widthIn(max = 520.dp)
            .padding(horizontal = 8.dp)
            .testTag("reader_selection_toolbar")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            // Row 1: 5 highlight color swatches + Note
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnnotationColorKey.entries.forEach { colorKey ->
                        val colorLabel = stringResource(colorKey.labelRes())
                        val swatchDesc = stringResource(R.string.selection_highlight_color_desc, colorLabel)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = swatchDesc
                                ) { onHighlightColor(colorKey) }
                                .semantics { contentDescription = swatchDesc }
                                .testTag("selection_highlight_${colorKey.name.lowercase()}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(colorKey.toDisplayColor())
                                    .border(1.dp, tokens.outline.copy(alpha = 0.45f), CircleShape)
                            )
                        }
                    }
                }

                SelectionToolbarActionButton(
                    icon = Icons.Outlined.NoteAlt,
                    label = stringResource(R.string.selection_action_note),
                    onClick = onAddNote,
                    modifier = Modifier.testTag("selection_action_note")
                )
            }

            HorizontalDivider(color = tokens.outline.copy(alpha = 0.22f))

            // Row 2: Copy, Share, Translate (if resolved), Dictionary (if resolved), Search in book, Read aloud
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SelectionToolbarActionButton(
                    icon = Icons.Outlined.ContentCopy,
                    label = stringResource(R.string.selection_action_copy),
                    onClick = onCopy,
                    modifier = Modifier.testTag("selection_action_copy")
                )
                SelectionToolbarActionButton(
                    icon = Icons.Outlined.Share,
                    label = stringResource(R.string.selection_action_share),
                    onClick = onShare,
                    modifier = Modifier.testTag("selection_action_share")
                )
                if (hasTranslateApp) {
                    SelectionToolbarActionButton(
                        icon = Icons.Outlined.Translate,
                        label = stringResource(R.string.selection_action_translate),
                        onClick = onTranslate,
                        modifier = Modifier.testTag("selection_action_translate")
                    )
                }
                if (hasDictionaryApp) {
                    SelectionToolbarActionButton(
                        icon = Icons.Outlined.MenuBook,
                        label = stringResource(R.string.selection_action_dictionary),
                        onClick = onDictionary,
                        modifier = Modifier.testTag("selection_action_dictionary")
                    )
                }
                SelectionToolbarActionButton(
                    icon = Icons.Outlined.Search,
                    label = stringResource(R.string.selection_action_search_in_book),
                    onClick = onSearchInBook,
                    modifier = Modifier.testTag("selection_action_search")
                )
                SelectionToolbarActionButton(
                    icon = Icons.AutoMirrored.Outlined.VolumeUp,
                    label = stringResource(R.string.selection_action_read_aloud),
                    onClick = onReadAloudFromHere,
                    modifier = Modifier.testTag("selection_action_read_aloud")
                )
            }
        }
    }
}

@Composable
private fun SelectionToolbarActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = tokens.onSurface,
            maxLines = 1
        )
    }
}

@Composable
fun HighlightNoteDialog(
    quotedText: String,
    initialColor: AnnotationColorKey = AnnotationColorKey.YELLOW,
    initialNote: String = "",
    onConfirm: (colorKey: AnnotationColorKey, noteText: String) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    var selectedColor by remember(initialColor) { mutableStateOf(initialColor) }
    var noteText by remember(initialNote) { mutableStateOf(initialNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = {
            Text(
                text = stringResource(R.string.annotation_add_note_title),
                color = tokens.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (quotedText.isNotBlank()) {
                    Text(
                        text = "“${quotedText.trim()}”",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                ColorSwatchSelectorRow(
                    selectedColor = selectedColor,
                    onSelectColor = { selectedColor = it }
                )
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    placeholder = { Text(stringResource(R.string.annotation_note_hint)) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("annotation_note_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedColor, noteText.trim()) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("annotation_note_save_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text(stringResource(R.string.settings_storage_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditHighlightBottomSheet(
    annotation: BookAnnotation,
    onChangeColor: (AnnotationColorKey) -> Unit,
    onSaveNote: (String?) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    var noteDraft by remember(annotation.id) { mutableStateOf(annotation.noteText.orEmpty()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .testTag("edit_highlight_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.annotation_edit_highlight_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.onSurface
                )
                if (annotation.isOrphaned) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.testTag("edit_highlight_orphaned_badge")
                    ) {
                        Text(
                            text = stringResource(R.string.annotation_orphaned_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (annotation.isOrphaned) {
                Text(
                    text = stringResource(R.string.annotation_orphaned_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (!annotation.quotedText.isNullOrBlank()) {
                Text(
                    text = "“${annotation.quotedText.trim()}”",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.annotation_color_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.onSurfaceVariant
                )
                ColorSwatchSelectorRow(
                    selectedColor = annotation.colorKey,
                    onSelectColor = onChangeColor
                )
            }

            OutlinedTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it },
                placeholder = { Text(stringResource(R.string.annotation_note_hint)) },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_highlight_note_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_highlight_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.annotation_delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_highlight_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.annotation_share_quote),
                            tint = tokens.primary
                        )
                    }
                }

                Button(
                    onClick = {
                        onSaveNote(noteDraft.trim().takeIf { it.isNotEmpty() })
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.primary,
                        contentColor = tokens.onPrimary
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("edit_highlight_save_button")
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ColorSwatchSelectorRow(
    selectedColor: AnnotationColorKey,
    onSelectColor: (AnnotationColorKey) -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnnotationColorKey.entries.forEach { colorKey ->
            val selected = colorKey == selectedColor
            val colorLabel = stringResource(colorKey.labelRes())
            val swatchDesc = stringResource(R.string.selection_highlight_color_desc, colorLabel)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = swatchDesc) {
                        onSelectColor(colorKey)
                    }
                    .semantics { contentDescription = swatchDesc }
                    .testTag("edit_color_${colorKey.name.lowercase()}")
            ) {
                Box(
                    modifier = Modifier
                        .size(if (selected) 32.dp else 26.dp)
                        .clip(CircleShape)
                        .background(colorKey.toDisplayColor())
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) tokens.onSurface else tokens.outline.copy(alpha = 0.45f),
                            shape = CircleShape
                        )
                )
            }
        }
    }
}

@Composable
fun BookmarkRibbonCornerButton(
    isBookmarked: Boolean,
    ribbonColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val desc = stringResource(R.string.reader_bookmark_corner_toggle)
    Box(
        contentAlignment = Alignment.TopEnd,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(56.dp)
            .clickable(role = Role.Button, onClickLabel = desc, onClick = onClick)
            .semantics { contentDescription = desc }
            .padding(end = 12.dp)
            .testTag("reader_bookmark_corner_tap")
    ) {
        if (isBookmarked) {
            Canvas(
                modifier = Modifier
                    .size(width = 22.dp, height = 36.dp)
                    .testTag("reader_bookmark_ribbon")
            ) {
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    lineTo(size.width / 2f, size.height * 0.72f)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(path = path, color = ribbonColor)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderContentsBottomSheet(
    initialTab: Int,
    toc: List<TocEntry>,
    bookmarks: List<BookAnnotation>,
    quotesAndNotes: List<BookAnnotation>,
    isCurrentPositionBookmarked: Boolean,
    onSelectTocEntry: (TocEntry) -> Unit,
    onToggleCurrentBookmark: () -> Unit,
    onJumpToAnnotation: (BookAnnotation) -> Unit,
    onEditAnnotation: (BookAnnotation) -> Unit,
    onDeleteAnnotation: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .testTag("reader_contents_sheet")
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = tokens.surface,
                contentColor = tokens.primary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.reader_tab_contents), maxLines = 1) },
                    modifier = Modifier.testTag("contents_tab_toc")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.reader_tab_bookmarks), maxLines = 1) },
                    modifier = Modifier.testTag("contents_tab_bookmarks")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text(stringResource(R.string.reader_tab_quotes_notes), maxLines = 1) },
                    modifier = Modifier.testTag("contents_tab_quotes")
                )
            }

            when (selectedTab) {
                0 -> {
                    if (toc.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.reader_toc_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(340.dp)
                                .padding(horizontal = 16.dp)
                                .testTag("reader_toc_list")
                        ) {
                            itemsIndexed(toc) { _, entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onDismiss()
                                            onSelectTocEntry(entry)
                                        }
                                        .padding(
                                            start = (8 + (entry.level.coerceAtMost(4) * 14)).dp,
                                            end = 8.dp,
                                            top = 12.dp,
                                            bottom = 12.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = tokens.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                HorizontalDivider(color = tokens.outline.copy(alpha = 0.2f))
                            }
                        }
                    }
                }

                1 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (isCurrentPositionBookmarked) {
                                OutlinedButton(
                                    onClick = onToggleCurrentBookmark,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("reader_toggle_bookmark_action")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BookmarkRemove,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.reader_remove_bookmark))
                                }
                            } else {
                                Button(
                                    onClick = onToggleCurrentBookmark,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("reader_toggle_bookmark_action")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BookmarkAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.reader_add_bookmark))
                                }
                            }
                        }

                        if (bookmarks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.reader_no_bookmarks),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(280.dp)
                                    .testTag("reader_bookmarks_list")
                            ) {
                                items(bookmarks, key = { it.id }) { bm ->
                                    val pct = (bm.locator.totalProgression * 100.0).roundToInt()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onJumpToAnnotation(bm)
                                                onDismiss()
                                            }
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Bookmark,
                                            contentDescription = null,
                                            tint = tokens.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = bm.quotedText?.takeIf { it.isNotBlank() }
                                                    ?: bm.locator.href.orEmpty(),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = tokens.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = stringResource(R.string.reader_total_percent, pct),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = tokens.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteAnnotation(bm.id) },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = stringResource(R.string.reader_bookmark_delete),
                                                tint = tokens.onSurfaceVariant
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.18f))
                                }
                            }
                        }
                    }
                }

                2 -> {
                    if (quotesAndNotes.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.reader_quotes_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(340.dp)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("reader_quotes_notes_list")
                        ) {
                            items(quotesAndNotes, key = { it.id }) { ann ->
                                val pct = (ann.locator.totalProgression * 100.0).roundToInt()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onJumpToAnnotation(ann)
                                            onDismiss()
                                        }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(ann.colorKey.toDisplayColor())
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (ann.kind == AnnotationKind.NOTE) {
                                                    Icons.Outlined.NoteAlt
                                                } else {
                                                    Icons.Outlined.FormatQuote
                                                },
                                                contentDescription = null,
                                                tint = tokens.primary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.reader_total_percent, pct),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = tokens.onSurfaceVariant
                                            )
                                            if (ann.isOrphaned) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.errorContainer,
                                                    modifier = Modifier.testTag("quote_orphaned_badge_${ann.id}")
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
                                        if (!ann.quotedText.isNullOrBlank()) {
                                            Text(
                                                text = ann.quotedText,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = tokens.onSurface,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (!ann.noteText.isNullOrBlank()) {
                                            Text(
                                                text = ann.noteText,
                                                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                                color = tokens.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onEditAnnotation(ann) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = stringResource(R.string.annotation_edit),
                                            tint = tokens.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteAnnotation(ann.id) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = stringResource(R.string.annotation_delete),
                                            tint = tokens.onSurfaceVariant
                                        )
                                    }
                                }
                                HorizontalDivider(color = tokens.outline.copy(alpha = 0.18f))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun AnnotationColorKey.labelRes(): Int = when (this) {
    AnnotationColorKey.YELLOW -> R.string.highlight_color_yellow
    AnnotationColorKey.GREEN -> R.string.highlight_color_green
    AnnotationColorKey.BLUE -> R.string.highlight_color_blue
    AnnotationColorKey.PINK -> R.string.highlight_color_pink
    AnnotationColorKey.ORANGE -> R.string.highlight_color_orange
}
