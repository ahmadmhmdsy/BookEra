package app.bookera.ui.library

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bookera.core.contracts.BookFormat
import app.bookera.data.scan.isComingSoon
import app.bookera.domain.model.BookCollection
import app.bookera.domain.model.FolderCount
import app.bookera.domain.model.FormatCount
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.NameCount
import app.bookera.domain.model.ReadingStatus
import app.bookera.ui.theme.LocalAppThemeTokens
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import app.bookera.R
import java.io.File
import kotlin.math.roundToInt

@Composable
fun FormatBadgeChip(
    format: BookFormat,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val badgeColors = tokens.formatBadgePalette.colorsFor(format)
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = badgeColors.container,
        modifier = modifier.testTag("format_chip_${format.name}")
    ) {
        Text(
            text = format.name,
            style = MaterialTheme.typography.labelSmall,
            color = badgeColors.content,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun BookCoverThumbnail(
    book: LibraryBook,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val badgeColors = tokens.formatBadgePalette.colorsFor(book.format)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = badgeColors.container.copy(alpha = 0.72f),
        modifier = modifier
    ) {
        val coverFile = book.coverPath?.takeIf { it.isNotBlank() }?.let(::File)
        if (coverFile != null) {
            val context = LocalContext.current
            // Explicit cache key: Coil's FileKeyer would call File.lastModified() on the main thread.
            val request = remember(coverFile) {
                ImageRequest.Builder(context)
                    .data(coverFile)
                    .memoryCacheKey("cover:${coverFile.path}")
                    .build()
            }
            SubcomposeAsyncImage(
                model = request,
                contentDescription = stringResource(R.string.library_book_cover_desc, book.title),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = {
                    CoverPlaceholderContent(book = book, contentColor = badgeColors.content)
                },
                error = {
                    CoverPlaceholderContent(book = book, contentColor = badgeColors.content)
                }
            )
        } else {
            CoverPlaceholderContent(book = book, contentColor = badgeColors.content)
        }
    }
}

@Composable
private fun CoverPlaceholderContent(
    book: LibraryBook,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = book.format.name,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BookListItemCard(
    book: LibraryBook,
    isDuplicate: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val context = LocalContext.current
    val cardAlpha = if (book.isAvailable) 1f else 0.55f

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tokens.surface,
        tonalElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .alpha(cardAlpha)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("book_item_${book.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCoverThumbnail(
                book = book,
                modifier = Modifier.size(width = 58.dp, height = 82.dp)
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val authorText = book.author?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.library_unknown_author)
                Text(
                    text = authorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (!book.series.isNullOrBlank()) {
                    val seriesLabel = buildString {
                        append(book.series)
                        val idx = book.seriesIndex
                        if (idx != null) {
                            append(" #")
                            append(if (idx % 1f == 0f) idx.toInt().toString() else idx.toString())
                        }
                    }
                    Text(
                        text = seriesLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    FormatBadgeChip(format = book.format)

                    Text(
                        text = Formatter.formatShortFileSize(context, book.fileSizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )

                    if (book.isFavorite) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = stringResource(R.string.section_favorites),
                            tint = tokens.secondaryAccent,
                            modifier = Modifier
                                .size(15.dp)
                                .align(Alignment.CenterVertically)
                        )
                    }

                    if (book.format.isComingSoon()) {
                        StatusBadgePill(text = stringResource(R.string.library_book_coming_soon))
                    }
                    if (!book.isAvailable) {
                        StatusBadgePill(
                            text = stringResource(R.string.library_book_unavailable),
                            isWarning = true
                        )
                    }
                    if (isDuplicate) {
                        StatusBadgePill(text = stringResource(R.string.library_book_duplicate))
                    }
                }

                val clampedProgress = book.progress.toFloat().coerceIn(0f, 1f)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { clampedProgress },
                        color = tokens.primary,
                        trackColor = tokens.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                    Text(
                        text = "${(clampedProgress * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onMenuClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("book_menu_${book.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.library_book_more_actions),
                    tint = tokens.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BookGridItemCard(
    book: LibraryBook,
    isDuplicate: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val cardAlpha = if (book.isAvailable) 1f else 0.55f
    val clampedProgress = book.progress.toFloat().coerceIn(0f, 1f)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tokens.surface,
        tonalElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .alpha(cardAlpha)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("book_grid_item_${book.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
            ) {
                BookCoverThumbnail(
                    book = book,
                    modifier = Modifier.fillMaxSize()
                )

                FormatBadgeChip(
                    format = book.format,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (book.isFavorite) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = tokens.surface.copy(alpha = 0.85f),
                            modifier = Modifier.padding(end = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = stringResource(R.string.section_favorites),
                                tint = tokens.secondaryAccent,
                                modifier = Modifier
                                    .padding(4.dp)
                                    .size(14.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onMenuClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("book_grid_menu_${book.id}")
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = tokens.surface.copy(alpha = 0.85f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.library_book_more_actions),
                                tint = tokens.onSurface,
                                modifier = Modifier.padding(4.dp)
                            )
                        }
                    }
                }

                LinearProgressIndicator(
                    progress = { clampedProgress },
                    color = tokens.primary,
                    trackColor = tokens.surface.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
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

                if (!book.isAvailable || isDuplicate || book.format.isComingSoon()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        if (!book.isAvailable) {
                            StatusBadgePill(
                                text = stringResource(R.string.library_book_unavailable),
                                isWarning = true
                            )
                        }
                        if (isDuplicate) {
                            StatusBadgePill(text = stringResource(R.string.library_book_duplicate))
                        }
                        if (book.format.isComingSoon()) {
                            StatusBadgePill(text = stringResource(R.string.library_book_coming_soon))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadgePill(
    text: String,
    isWarning: Boolean = false
) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isWarning) MaterialTheme.colorScheme.errorContainer else tokens.surfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (isWarning) MaterialTheme.colorScheme.onErrorContainer else tokens.primary,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun CollectionsListContent(
    collections: List<BookCollection>,
    searchQuery: String,
    onOpenCollection: (BookCollection) -> Unit,
    onRenameCollection: (BookCollection) -> Unit,
    onDeleteCollection: (BookCollection) -> Unit,
    onCreateCollection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = if (searchQuery.isBlank()) {
        collections
    } else {
        collections.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    if (filtered.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            SectionEmptyState(
                section = LibrarySection.COLLECTIONS,
                drillDown = LibraryDrillDown.None,
                isScopedMode = false,
                hasActiveFilters = searchQuery.isNotBlank(),
                onPrimaryAction = onCreateCollection,
                primaryActionLabel = stringResource(R.string.collection_create)
            )
        }
        return
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .testTag("collections_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filtered, key = { it.id }) { collection ->
                val tokens = LocalAppThemeTokens.current
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenCollection(collection) }
                        .testTag("collection_item_${collection.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CollectionsBookmark,
                            contentDescription = null,
                            tint = tokens.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = collection.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = pluralStringResource(
                                    R.plurals.library_books_count,
                                    collection.bookCount,
                                    collection.bookCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onRenameCollection(collection) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("rename_collection_${collection.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.collection_rename),
                                tint = tokens.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onDeleteCollection(collection) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("delete_collection_${collection.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.collection_delete),
                                tint = tokens.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AuthorsListContent(
    authors: List<NameCount>,
    searchQuery: String,
    onOpenAuthor: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = if (searchQuery.isBlank()) {
        authors
    } else {
        authors.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }
    FacetCountListContent(
        items = filtered,
        keySelector = { it.name },
        titleSelector = { it.name },
        subtitleSelector = null,
        countSelector = { it.count },
        icon = Icons.Outlined.PersonOutline,
        emptySection = LibrarySection.AUTHORS,
        hasActiveFilters = searchQuery.isNotBlank(),
        testTag = "authors_list",
        onItemClick = { onOpenAuthor(it.name) },
        modifier = modifier
    )
}

@Composable
fun SeriesListContent(
    seriesList: List<NameCount>,
    searchQuery: String,
    onOpenSeries: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = if (searchQuery.isBlank()) {
        seriesList
    } else {
        seriesList.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }
    FacetCountListContent(
        items = filtered,
        keySelector = { it.name },
        titleSelector = { it.name },
        subtitleSelector = null,
        countSelector = { it.count },
        icon = Icons.Outlined.AutoAwesomeMotion,
        emptySection = LibrarySection.SERIES,
        hasActiveFilters = searchQuery.isNotBlank(),
        testTag = "series_list",
        onItemClick = { onOpenSeries(it.name) },
        modifier = modifier
    )
}

@Composable
fun FormatsListContent(
    formats: List<FormatCount>,
    searchQuery: String,
    onOpenFormat: (BookFormat) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = if (searchQuery.isBlank()) {
        formats
    } else {
        formats.filter { it.format.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    if (filtered.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            SectionEmptyState(
                section = LibrarySection.FORMATS,
                drillDown = LibraryDrillDown.None,
                isScopedMode = false,
                hasActiveFilters = searchQuery.isNotBlank()
            )
        }
        return
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .testTag("formats_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filtered, key = { it.format.name }) { item ->
                val tokens = LocalAppThemeTokens.current
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenFormat(item.format) }
                        .testTag("format_group_${item.format.name}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FormatBadgeChip(format = item.format)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = item.format.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (item.format.isComingSoon()) {
                            StatusBadgePill(text = stringResource(R.string.library_book_coming_soon))
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = pluralStringResource(R.plurals.library_books_count, item.count, item.count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FoldersListContent(
    folders: List<FolderCount>,
    searchQuery: String,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = if (searchQuery.isBlank()) {
        folders
    } else {
        folders.filter { it.folderPath.contains(searchQuery.trim(), ignoreCase = true) }
    }
    FacetCountListContent(
        items = filtered,
        keySelector = { it.folderPath },
        titleSelector = { folder ->
            folder.folderPath.trimEnd('/').substringAfterLast('/').ifBlank { folder.folderPath }
        },
        subtitleSelector = { it.folderPath },
        countSelector = { it.count },
        icon = Icons.Outlined.Folder,
        emptySection = LibrarySection.FOLDERS,
        hasActiveFilters = searchQuery.isNotBlank(),
        testTag = "folders_list",
        onItemClick = { onOpenFolder(it.folderPath) },
        modifier = modifier
    )
}

@Composable
private fun <T> FacetCountListContent(
    items: List<T>,
    keySelector: (T) -> String,
    titleSelector: (T) -> String,
    subtitleSelector: ((T) -> String)?,
    countSelector: (T) -> Int,
    icon: ImageVector,
    emptySection: LibrarySection,
    hasActiveFilters: Boolean,
    testTag: String,
    onItemClick: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            SectionEmptyState(
                section = emptySection,
                drillDown = LibraryDrillDown.None,
                isScopedMode = false,
                hasActiveFilters = hasActiveFilters
            )
        }
        return
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .testTag(testTag),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = keySelector) { item ->
                val tokens = LocalAppThemeTokens.current
                val count = countSelector(item)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onItemClick(item) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = tokens.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleSelector(item),
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = subtitleSelector?.invoke(item)
                            if (!sub.isNullOrBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = pluralStringResource(R.plurals.library_books_count, count, count),
                            style = MaterialTheme.typography.labelLarge,
                            color = tokens.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionEmptyState(
    section: LibrarySection,
    drillDown: LibraryDrillDown,
    isScopedMode: Boolean,
    hasActiveFilters: Boolean = false,
    onClearFilters: (() -> Unit)? = null,
    onPrimaryAction: (() -> Unit)? = null,
    primaryActionLabel: String? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current

    val (icon, titleRes, bodyRes) = when {
        hasActiveFilters -> Triple(
            Icons.AutoMirrored.Outlined.MenuBook,
            R.string.empty_filtered_title,
            R.string.empty_filtered_body
        )
        drillDown is LibraryDrillDown.CollectionBooks -> Triple(
            Icons.Outlined.CollectionsBookmark,
            R.string.empty_collection_books_title,
            R.string.empty_collection_books_body
        )
        drillDown != LibraryDrillDown.None -> Triple(
            Icons.AutoMirrored.Outlined.LibraryBooks,
            R.string.empty_filtered_title,
            R.string.empty_filtered_body
        )
        else -> when (section) {
            LibrarySection.READING_NOW -> Triple(
                Icons.AutoMirrored.Outlined.MenuBook,
                R.string.empty_reading_now_title,
                R.string.empty_reading_now_body
            )
            LibrarySection.ALL_BOOKS -> Triple(
                Icons.AutoMirrored.Outlined.LibraryBooks,
                R.string.library_empty_title,
                if (isScopedMode) R.string.library_empty_scoped_hint else R.string.library_empty_body
            )
            LibrarySection.FAVORITES -> Triple(
                Icons.Outlined.FavoriteBorder,
                R.string.empty_favorites_title,
                R.string.empty_favorites_body
            )
            LibrarySection.TO_READ -> Triple(
                Icons.Filled.Bookmark,
                R.string.empty_to_read_title,
                R.string.empty_to_read_body
            )
            LibrarySection.HAVE_READ -> Triple(
                Icons.Outlined.DoneAll,
                R.string.empty_have_read_title,
                R.string.empty_have_read_body
            )
            LibrarySection.COLLECTIONS -> Triple(
                Icons.Outlined.CollectionsBookmark,
                R.string.empty_collections_title,
                R.string.empty_collections_body
            )
            LibrarySection.AUTHORS -> Triple(
                Icons.Outlined.PersonOutline,
                R.string.empty_authors_title,
                R.string.empty_authors_body
            )
            LibrarySection.SERIES -> Triple(
                Icons.Outlined.AutoAwesomeMotion,
                R.string.empty_series_title,
                R.string.empty_series_body
            )
            LibrarySection.FORMATS -> Triple(
                Icons.Outlined.Style,
                R.string.empty_formats_title,
                R.string.empty_formats_body
            )
            LibrarySection.FOLDERS -> Triple(
                Icons.Outlined.Folder,
                R.string.empty_folders_title,
                R.string.empty_folders_body
            )
            LibrarySection.QUOTES_AND_NOTES -> Triple(
                Icons.Outlined.FormatQuote,
                R.string.empty_quotes_notes_title,
                R.string.empty_quotes_notes_body
            )
            LibrarySection.TRASH -> Triple(
                Icons.Outlined.DeleteOutline,
                R.string.empty_trash_title,
                R.string.empty_trash_body
            )
        }
    }

    Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .testTag("section_empty_state_${section.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(104.dp),
            contentAlignment = Alignment.Center
        ) {
            val circlePrimary = tokens.primaryContainer
            val circleAccent = tokens.secondaryAccent.copy(alpha = 0.22f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = circleAccent,
                    radius = size.minDimension * 0.44f,
                    center = Offset(size.width * 0.56f, size.height * 0.44f)
                )
                drawCircle(
                    color = circlePrimary,
                    radius = size.minDimension * 0.40f,
                    center = Offset(size.width * 0.46f, size.height * 0.54f)
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.onPrimaryContainer,
                modifier = Modifier.size(40.dp)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.headlineSmall,
            color = tokens.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(bodyRes),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (hasActiveFilters && onClearFilters != null) {
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(
                onClick = onClearFilters,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("clear_filters_button")
            ) {
                Text(stringResource(R.string.library_clear_filters))
            }
        } else if (onPrimaryAction != null && primaryActionLabel != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onPrimaryAction,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("empty_state_primary_action")
            ) {
                Text(primaryActionLabel)
            }
        } else if (section == LibrarySection.ALL_BOOKS && drillDown == LibraryDrillDown.None) {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tokens.surface,
                tonalElevation = 1.dp
            ) {
                Text(
                    text = stringResource(R.string.library_empty_formats_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

fun ReadingStatus.labelRes(): Int = when (this) {
    ReadingStatus.NONE -> R.string.status_none
    ReadingStatus.READING_NOW -> R.string.section_reading_now
    ReadingStatus.TO_READ -> R.string.section_to_read
    ReadingStatus.HAVE_READ -> R.string.section_have_read
}
