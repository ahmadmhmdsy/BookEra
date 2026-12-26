package app.bookera.ui.screens.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.domain.reader.PageMargins
import app.bookera.domain.reader.PageView
import app.bookera.ui.theme.LocalAppThemeTokens
import kotlin.math.roundToInt

/**
 * Crop and split controls for a paged book. "Start" is the side reading begins on, so in a book that
 * turns right to left it is the right margin; the saved [PageMargins] still speaks of left and right.
 */
@Composable
internal fun ReaderPageViewSettings(
    pageView: PageView,
    isRtlPageTurn: Boolean,
    onMarginsChange: (PageMargins) -> Unit,
    onMarginsChangeFinished: () -> Unit,
    onSplitSpreadsChange: (Boolean) -> Unit,
    onDetectMargins: () -> Unit,
    onResetPageView: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val margins = pageView.margins
    val startMargin = if (isRtlPageTurn) margins.right else margins.left
    val endMargin = if (isRtlPageTurn) margins.left else margins.right
    val setStart: (Float) -> Unit = { value ->
        onMarginsChange(
            if (isRtlPageTurn) margins.copy(right = value) else margins.copy(left = value)
        )
    }
    val setEnd: (Float) -> Unit = { value ->
        onMarginsChange(
            if (isRtlPageTurn) margins.copy(left = value) else margins.copy(right = value)
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SectionLabel(stringResource(R.string.reader_page_view))
        Text(
            text = stringResource(R.string.reader_page_view_desc),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onDetectMargins,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("reader_page_view_auto_crop_button")
            ) {
                Text(text = stringResource(R.string.reader_page_view_auto_crop))
            }
            OutlinedButton(
                onClick = onResetPageView,
                enabled = margins != PageMargins.NONE,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("reader_page_view_reset_button")
            ) {
                Text(text = stringResource(R.string.reader_page_view_reset_crop))
            }
        }

        CropMarginSlider(
            label = stringResource(
                R.string.reader_page_view_crop_start,
                (startMargin * 100f).roundToInt()
            ),
            value = startMargin,
            onChange = setStart,
            onChangeFinished = onMarginsChangeFinished,
            sliderTag = "reader_crop_start_slider",
            valueTag = "reader_crop_start_value"
        )
        CropMarginSlider(
            label = stringResource(
                R.string.reader_page_view_crop_top,
                (margins.top * 100f).roundToInt()
            ),
            value = margins.top,
            onChange = { value -> onMarginsChange(margins.copy(top = value)) },
            onChangeFinished = onMarginsChangeFinished,
            sliderTag = "reader_crop_top_slider",
            valueTag = "reader_crop_top_value"
        )
        CropMarginSlider(
            label = stringResource(
                R.string.reader_page_view_crop_end,
                (endMargin * 100f).roundToInt()
            ),
            value = endMargin,
            onChange = setEnd,
            onChangeFinished = onMarginsChangeFinished,
            sliderTag = "reader_crop_end_slider",
            valueTag = "reader_crop_end_value"
        )
        CropMarginSlider(
            label = stringResource(
                R.string.reader_page_view_crop_bottom,
                (margins.bottom * 100f).roundToInt()
            ),
            value = margins.bottom,
            onChange = { value -> onMarginsChange(margins.copy(bottom = value)) },
            onChangeFinished = onMarginsChangeFinished,
            sliderTag = "reader_crop_bottom_slider",
            valueTag = "reader_crop_bottom_value"
        )

        SwitchRow(
            title = stringResource(R.string.reader_page_view_split),
            subtitle = stringResource(R.string.reader_page_view_split_desc),
            checked = pageView.splitSpreads,
            onCheckedChange = onSplitSpreadsChange,
            switchTag = "reader_split_spreads_switch"
        )
    }
}

@Composable
private fun CropMarginSlider(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
    sliderTag: String,
    valueTag: String
) {
    val tokens = LocalAppThemeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurface,
            modifier = Modifier.testTag(valueTag)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = 0f..PageMargins.MAX,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(sliderTag)
        )
    }
}
