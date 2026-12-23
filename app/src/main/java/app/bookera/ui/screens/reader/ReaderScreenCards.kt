package app.bookera.ui.screens.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.core.contracts.BookFormat
import app.bookera.ui.components.CopyCrashReportButton
import app.bookera.ui.theme.LocalAppThemeTokens

@Composable
internal fun ComingSoonCard(format: BookFormat) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .testTag("reader_coming_soon_card")
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.HourglassTop,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(R.string.reader_coming_soon_title, format.name),
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.reader_coming_soon_body, format.name),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/** Shows invisible characters as codes: some of them reorder text and can disguise an address. */
internal fun visibleLinkAddress(link: String): String =
    Regex("[\\p{Cc}\\p{Cf}]").replace(link) { "\\u%04X".format(java.util.Locale.ROOT, it.value.codePointAt(0)) }

@Composable
internal fun ExternalLinkDialog(
    link: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("reader_external_link_dialog"),
        title = { Text(stringResource(R.string.reader_external_link_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.reader_external_link_body))
                Text(
                    text = visibleLinkAddress(link),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        textDirection = TextDirection.Ltr
                    ),
                    modifier = Modifier.testTag("reader_external_link_address")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onOpen,
                modifier = Modifier.testTag("reader_external_link_open")
            ) {
                Text(stringResource(R.string.reader_external_link_open))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("reader_external_link_cancel")
            ) {
                Text(stringResource(R.string.reader_external_link_cancel))
            }
        }
    )
}

@Composable
internal fun ReaderErrorCard(
    kind: app.bookera.ui.screens.reader.ReaderErrorKind,
    detail: String?,
    readCrashReport: suspend () -> String?,
    onRetry: () -> Unit,
    onBackToLibrary: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val crashReport by produceState<String?>(null) { value = readCrashReport() }
    val titleRes = when (kind) {
        app.bookera.ui.screens.reader.ReaderErrorKind.FILE_DISAPPEARED ->
            R.string.reader_error_disappeared_title
        app.bookera.ui.screens.reader.ReaderErrorKind.CORRUPTED_FILE ->
            R.string.reader_error_corrupted_title
        else -> R.string.reader_error_title
    }
    val bodyText = when (kind) {
        app.bookera.ui.screens.reader.ReaderErrorKind.BOOK_NOT_FOUND ->
            stringResource(R.string.reader_error_missing_book)
        app.bookera.ui.screens.reader.ReaderErrorKind.FILE_UNAVAILABLE ->
            stringResource(R.string.reader_error_unavailable_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.FILE_DISAPPEARED ->
            stringResource(R.string.reader_error_disappeared_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.CORRUPTED_FILE ->
            stringResource(R.string.reader_error_corrupted_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.TOO_LARGE ->
            stringResource(R.string.reader_error_too_large_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.EMPTY_CONTENT ->
            stringResource(R.string.reader_error_empty_content)
        app.bookera.ui.screens.reader.ReaderErrorKind.PASSWORD_NEEDED,
        app.bookera.ui.screens.reader.ReaderErrorKind.PASSWORD_WRONG ->
            stringResource(R.string.reader_password_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.UNKNOWN ->
            detail?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.reader_error_missing_book)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .testTag("reader_error_card")
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBackToLibrary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_error_back_button")
                ) {
                    Text(stringResource(R.string.reader_back_to_library))
                }
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_retry_button")
                ) {
                    Text(stringResource(R.string.reader_retry))
                }
            }
            crashReport?.let { CopyCrashReportButton(it) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderFootnoteSheet(
    footnote: ActiveFootnote,
    onGoToNote: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        modifier = Modifier.testTag("reader_footnote_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.reader_footnote_title, footnote.id),
                style = MaterialTheme.typography.titleMedium,
                color = tokens.onSurface
            )
            HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
            Text(
                text = footnote.text,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_footnote_body")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("footnote_close_button")
                ) {
                    Text(stringResource(R.string.action_close))
                }
                if (footnote.targetLocator != null) {
                    Spacer(modifier = Modifier.widthIn(min = 8.dp))
                    Button(
                        onClick = onGoToNote,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("footnote_go_to_note_button")
                    ) {
                        Text(stringResource(R.string.reader_footnote_go_to_note))
                    }
                }
            }
        }
    }
}
