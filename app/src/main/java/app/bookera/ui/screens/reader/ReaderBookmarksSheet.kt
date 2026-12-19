package app.bookera.ui.screens.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bookera.domain.model.BookAnnotation
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.R
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderBookmarksBottomSheet(
    bookmarks: List<BookAnnotation>,
    isCurrentPositionBookmarked: Boolean,
    onToggleCurrentBookmark: () -> Unit,
    onJumpToBookmark: (BookAnnotation) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("reader_bookmarks_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.reader_bookmarks),
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.onSurface
                )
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

            HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))

            if (bookmarks.isEmpty()) {
                Text(
                    text = stringResource(R.string.reader_no_bookmarks),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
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
                                    onJumpToBookmark(bm)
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
                                onClick = { onDeleteBookmark(bm.id) },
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
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
