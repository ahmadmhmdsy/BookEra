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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.BookAnnotation
import app.bookera.ui.theme.LocalAppThemeTokens

/**
 * The toolbar stays at [defaultTop] unless it would hide the [selection]; then it goes below it.
 * A selection that leaves no room below keeps the toolbar at the top.
 */
internal fun selectionToolbarTop(
    defaultTop: Int,
    toolbarHeight: Int,
    selection: IntRange?,
    screenHeight: Int,
    gap: Int
): Int {
    if (selection == null) return defaultTop
    val hidesSelection = selection.first < defaultTop + toolbarHeight && selection.last > defaultTop
    val below = selection.last + gap
    return if (hidesSelection && below + toolbarHeight <= screenHeight) below else defaultTop
}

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
    /** Null where the book cannot be read aloud, which hides the action. */
    onReadAloudFromHere: (() -> Unit)?,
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
                if (onReadAloudFromHere != null) {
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

private fun AnnotationColorKey.labelRes(): Int = when (this) {
    AnnotationColorKey.YELLOW -> R.string.highlight_color_yellow
    AnnotationColorKey.GREEN -> R.string.highlight_color_green
    AnnotationColorKey.BLUE -> R.string.highlight_color_blue
    AnnotationColorKey.PINK -> R.string.highlight_color_pink
    AnnotationColorKey.ORANGE -> R.string.highlight_color_orange
}
