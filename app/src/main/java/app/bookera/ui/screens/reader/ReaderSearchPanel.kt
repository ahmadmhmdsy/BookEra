package app.bookera.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.core.contracts.Locator
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.ui.theme.LocalAppThemeTokens

@Composable
internal fun SearchBarPanel(
    query: String,
    isSearching: Boolean,
    results: List<Locator>,
    activeIndex: Int,
    matchTypedTashkeel: Boolean,
    showTashkeelOption: Boolean,
    showNoResults: Boolean,
    /** Only the counter and the previous and next buttons, to leave the page in view. */
    collapsed: Boolean,
    onExpand: () -> Unit,
    onMatchTypedTashkeelChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onResultClick: (Int) -> Unit,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = if (collapsed) 0.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!collapsed) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = { Text(stringResource(R.string.reader_search_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reader_search_input")
                    )
                    Button(
                        onClick = onSearch,
                        enabled = !isSearching,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_search_submit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = stringResource(R.string.reader_search)
                        )
                    }
                }

                if (showTashkeelOption) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = matchTypedTashkeel,
                                role = Role.Switch,
                                onValueChange = onMatchTypedTashkeelChange
                            )
                            .testTag("reader_search_tashkeel_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Switch(
                            checked = matchTypedTashkeel,
                            onCheckedChange = null
                        )
                        Text(
                            text = stringResource(R.string.reader_search_match_tashkeel),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val trimmedQuery = query.trim()
                    if (trimmedQuery.isNotEmpty()) {
                        val queryHasTashkeel = ReaderTextUtils.containsArabicTashkeel(trimmedQuery)
                        when {
                            matchTypedTashkeel && !queryHasTashkeel -> Text(
                                text = stringResource(R.string.reader_search_tashkeel_hint_narrow),
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.onSurfaceVariant,
                                modifier = Modifier.testTag("reader_search_tashkeel_narrow_hint")
                            )
                            !matchTypedTashkeel && queryHasTashkeel -> Text(
                                text = stringResource(R.string.reader_search_tashkeel_hint_ignored),
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.onSurfaceVariant,
                                modifier = Modifier.testTag("reader_search_tashkeel_ignored_hint")
                            )
                        }
                    }
                }
            }

            if (isSearching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (results.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val currentDisplay = if (activeIndex in results.indices) activeIndex + 1 else 1
                    Text(
                        text = stringResource(R.string.reader_search_match_counter, currentDisplay, results.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.primary,
                        modifier = Modifier.testTag("reader_search_counter")
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (collapsed) {
                            IconButton(
                                onClick = onExpand,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_search_expand_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.reader_search_show_results),
                                    tint = tokens.onSurface
                                )
                            }
                        }
                        IconButton(
                            onClick = onPreviousMatch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_search_prev_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.reader_search_prev_match),
                                tint = tokens.onSurface
                            )
                        }
                        IconButton(
                            onClick = onNextMatch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_search_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.reader_search_next_match),
                                tint = tokens.onSurface
                            )
                        }
                    }
                }

                if (!collapsed) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .testTag("reader_search_results_list")
                    ) {
                        itemsIndexed(results) { index, loc ->
                            val isActive = index == activeIndex
                            val annotated = buildAnnotatedString {
                                if (!loc.textBefore.isNullOrBlank()) {
                                    append("…${loc.textBefore.onOneLine()}")
                                }
                                withStyle(
                                    SpanStyle(
                                        fontWeight = FontWeight.Bold,
                                        color = tokens.primary,
                                        background = tokens.primaryContainer.copy(alpha = if (isActive) 0.85f else 0.35f)
                                    )
                                ) {
                                    append(loc.highlight.orEmpty().onOneLine())
                                }
                                if (!loc.textAfter.isNullOrBlank()) {
                                    append("${loc.textAfter.onOneLine()}…")
                                }
                            }
                            Surface(
                                color = if (isActive) tokens.primaryContainer.copy(alpha = 0.28f) else Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onResultClick(index) }
                                    .testTag("reader_search_result_$index")
                            ) {
                                Text(
                                    text = annotated,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                                )
                            }
                            HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))
                        }
                    }
                }
            } else if (showNoResults) {
                Text(
                    text = stringResource(R.string.reader_search_no_results),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                    modifier = Modifier.testTag("reader_search_no_results")
                )
            }
        }
    }
}

// Paragraph breaks and picture placeholders (U+FFFC) would push the match out of the two-line preview.
private val previewGaps = Regex("[\\s\\uFFFC]+")

private fun String.onOneLine(): String = replace(previewGaps, " ")
