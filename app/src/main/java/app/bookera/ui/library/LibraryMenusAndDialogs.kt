package app.bookera.ui.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toFile
import app.bookera.core.contracts.BookFormat
import app.bookera.domain.model.BookCollection
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.ReadingStatus
import app.bookera.ui.theme.LocalAppThemeTokens
import com.example.R
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookActionsBottomSheet(
    book: LibraryBook,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onMarkStatus: (ReadingStatus) -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenCollections: () -> Unit,
    onShareFile: () -> Unit,
    onShowLocation: () -> Unit,
    onShowDetails: () -> Unit,
    onMoveToTrash: () -> Unit,
    onRestore: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookCoverThumbnail(
                    book = book,
                    modifier = Modifier.size(width = 48.dp, height = 66.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = book.author?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.library_unknown_author),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    FormatBadgeChip(format = book.format)
                }
            }

            HorizontalDivider(
                color = tokens.outline.copy(alpha = 0.35f),
                modifier = Modifier.padding(vertical = 6.dp)
            )

            SheetActionRow(
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                label = stringResource(R.string.book_action_open),
                testTag = "book_action_open",
                onClick = {
                    onDismiss()
                    onOpen()
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.book_action_mark_status),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ReadingStatus.entries.forEach { status ->
                        FilterChip(
                            selected = book.readingStatus == status,
                            onClick = {
                                onMarkStatus(status)
                                onDismiss()
                            },
                            label = { Text(stringResource(status.labelRes())) }
                        )
                    }
                }
            }

            SheetActionRow(
                icon = if (book.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                label = stringResource(
                    if (book.isFavorite) R.string.book_action_unfavorite else R.string.book_action_favorite
                ),
                testTag = "book_action_favorite",
                onClick = {
                    onToggleFavorite()
                    onDismiss()
                }
            )

            SheetActionRow(
                icon = Icons.Outlined.CollectionsBookmark,
                label = stringResource(R.string.book_action_add_to_collection),
                testTag = "book_action_collections",
                onClick = {
                    onDismiss()
                    onOpenCollections()
                }
            )

            SheetActionRow(
                icon = Icons.Outlined.Share,
                label = stringResource(R.string.book_action_share),
                testTag = "book_action_share",
                onClick = {
                    onDismiss()
                    onShareFile()
                }
            )

            SheetActionRow(
                icon = Icons.Outlined.FolderOpen,
                label = stringResource(R.string.book_action_show_location),
                testTag = "book_action_location",
                onClick = {
                    onDismiss()
                    onShowLocation()
                }
            )

            SheetActionRow(
                icon = Icons.Outlined.Info,
                label = stringResource(R.string.book_action_details),
                testTag = "book_action_details",
                onClick = {
                    onDismiss()
                    onShowDetails()
                }
            )

            if (book.isInTrash) {
                SheetActionRow(
                    icon = Icons.Outlined.RestoreFromTrash,
                    label = stringResource(R.string.book_action_restore),
                    testTag = "book_action_restore",
                    onClick = {
                        onRestore()
                        onDismiss()
                    }
                )
            } else {
                SheetActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = stringResource(R.string.book_action_move_to_trash),
                    testTag = "book_action_trash",
                    onClick = {
                        onMoveToTrash()
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.onSurface
        )
    }
}

@Composable
fun BookCollectionsDialog(
    book: LibraryBook,
    collections: List<BookCollection>,
    assignedCollectionIds: Set<Long>,
    onToggleCollection: (collectionId: Long, assign: Boolean) -> Unit,
    onCreateAndAssign: (name: String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.book_action_add_to_collection))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (collections.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                    ) {
                        items(collections, key = { it.id }) { collection ->
                            val isMember = collection.id in assignedCollectionIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable { onToggleCollection(collection.id, !isMember) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isMember,
                                    onCheckedChange = { checked ->
                                        onToggleCollection(collection.id, checked)
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = collection.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.empty_collections_body),
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                HorizontalDivider()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(stringResource(R.string.collection_name_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("inline_new_collection_input")
                    )
                    TextButton(
                        onClick = {
                            val trimmed = newName.trim()
                            if (trimmed.isNotEmpty()) {
                                onCreateAndAssign(trimmed)
                                newName = ""
                            }
                        },
                        enabled = newName.trim().isNotEmpty(),
                        modifier = Modifier.testTag("inline_create_collection_button")
                    ) {
                        Icon(imageVector = Icons.Outlined.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.collection_create_short))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        }
    )
}

@Composable
fun CollectionNameDialog(
    title: String,
    initialName: String = "",
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.collection_name_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("collection_name_input")
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onConfirm(trimmed)
                    }
                },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.testTag("collection_name_confirm")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_storage_cancel))
            }
        }
    )
}

@Composable
fun DeleteCollectionConfirmDialog(
    collection: BookCollection,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.collection_delete)) },
        text = {
            Text(stringResource(R.string.collection_delete_confirm, collection.name))
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("collection_delete_confirm")
            ) {
                Text(stringResource(R.string.collection_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_storage_cancel))
            }
        }
    )
}

@Composable
fun FileLocationDialog(
    book: LibraryBook,
    onDismiss: () -> Unit,
    onCopiedPath: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val resolvedPath = book.folderPath?.takeIf { it.isNotBlank() } ?: book.uri

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_action_show_location)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow(
                    label = stringResource(R.string.details_file_name),
                    value = book.displayName
                )
                DetailRow(
                    label = stringResource(R.string.details_folder),
                    value = book.folderPath ?: stringResource(R.string.details_scoped_storage)
                )
                DetailRow(
                    label = stringResource(R.string.details_uri),
                    value = book.uri
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(resolvedPath))
                    onCopiedPath()
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.action_copy_path))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun BookDetailsDialog(
    book: LibraryBook,
    context: Context,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_action_details)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DetailRow(stringResource(R.string.details_title), book.title)
                DetailRow(
                    stringResource(R.string.details_author),
                    book.author ?: stringResource(R.string.library_unknown_author)
                )
                if (!book.series.isNullOrBlank()) {
                    val seriesVal = buildString {
                        append(book.series)
                        val idx = book.seriesIndex
                        if (idx != null) {
                            append(" #")
                            append(if (idx % 1f == 0f) idx.toInt().toString() else idx.toString())
                        }
                    }
                    DetailRow(stringResource(R.string.details_series), seriesVal)
                }
                DetailRow(stringResource(R.string.details_format), book.format.name)
                if (!book.language.isNullOrBlank()) {
                    DetailRow(stringResource(R.string.details_language), book.language)
                }
                DetailRow(
                    stringResource(R.string.details_file_size),
                    Formatter.formatFileSize(context, book.fileSizeBytes)
                )
                DetailRow(
                    stringResource(R.string.details_status),
                    stringResource(book.readingStatus.labelRes())
                )
                DetailRow(
                    stringResource(R.string.details_progress),
                    "${(book.progress.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%"
                )
                DetailRow(
                    stringResource(R.string.details_availability),
                    stringResource(
                        if (book.isAvailable) R.string.details_available_yes else R.string.library_book_unavailable
                    )
                )
                if (book.lastModifiedMs > 0L) {
                    DetailRow(
                        stringResource(R.string.details_modified),
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(book.lastModifiedMs))
                    )
                }
                DetailRow(stringResource(R.string.details_file_name), book.displayName)
                DetailRow(stringResource(R.string.details_file_hash), book.fileHash)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    val tokens = LocalAppThemeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.onSurface
        )
    }
}

fun shareBookFile(context: Context, book: LibraryBook): Boolean {
    val parsedUri = runCatching { Uri.parse(book.uri) }.getOrNull() ?: return false
    val shareUri: Uri = when (parsedUri.scheme) {
        "file" -> {
            val file = runCatching { parsedUri.toFile() }.getOrNull()
                ?.takeIf { it.exists() && it.canRead() }
                ?: return false
            runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            }.getOrNull() ?: return false
        }
        "content" -> parsedUri
        else -> return false
    }

    val mime = book.format.mimeType()
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, shareUri)
        putExtra(Intent.EXTRA_TITLE, book.title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(sendIntent, book.title).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

private fun BookFormat.mimeType(): String = when (this) {
    BookFormat.EPUB -> "application/epub+zip"
    BookFormat.PDF -> "application/pdf"
    BookFormat.TXT -> "text/plain"
    BookFormat.DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    BookFormat.DOC -> "application/msword"
    BookFormat.RTF -> "application/rtf"
    BookFormat.ODT -> "application/vnd.oasis.opendocument.text"
    BookFormat.CBZ -> "application/vnd.comicbook+zip"
    BookFormat.CBR -> "application/vnd.comicbook-rar"
    BookFormat.FB2 -> "application/x-fictionbook+xml"
    else -> "application/octet-stream"
}
