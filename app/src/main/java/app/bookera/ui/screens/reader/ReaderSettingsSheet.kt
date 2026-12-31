package app.bookera.ui.screens.reader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bookera.core.contracts.LayoutKind
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import app.bookera.domain.reader.PageMargins
import app.bookera.domain.reader.PageView
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.ui.theme.toFontFamily
import app.bookera.ui.theme.toTokens
import app.bookera.R
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsBottomSheet(
    settings: AppSettings,
    layoutKind: LayoutKind = LayoutKind.REFLOWABLE,
    isArabicBook: Boolean = false,
    activeBrightnessFollowSystem: Boolean = settings.brightnessFollowSystem,
    activeManualBrightness: Float = settings.manualBrightness,
    isImportingFont: Boolean = false,
    fontImportError: String? = null,
    onDismiss: () -> Unit,
    onColorModeChange: (ReaderColorMode) -> Unit,
    onFontChange: (ReaderFont) -> Unit,
    onSelectCustomFont: (String) -> Unit,
    onImportCustomFont: (Uri) -> Unit,
    onRemoveCustomFont: (ImportedFont) -> Unit,
    onDismissFontImportError: () -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onFontWeightChange: (ReaderFontWeight) -> Unit,
    onLineSpacingChange: (Float) -> Unit,
    onMarginsChange: (Int, Int) -> Unit,
    onParagraphIndentChange: (Float) -> Unit,
    onParagraphSpacingChange: (Float) -> Unit,
    onAlignmentChange: (ReaderAlignment) -> Unit,
    onHyphenationChange: (Boolean) -> Unit,
    onPageTurnDirectionChange: (PageTurnDirection) -> Unit,
    onContinuousScrollChange: (Boolean) -> Unit,
    onBrightnessFollowSystemChange: (Boolean) -> Unit,
    onManualBrightnessChange: (Float) -> Unit,
    onOrientationChange: (ReaderOrientation) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onVolumeKeysTurnPagesChange: (Boolean) -> Unit,
    onOpenVoicesAndEngines: () -> Unit = {},
    pageView: PageView = PageView(),
    isRtlPageTurn: Boolean = false,
    onPagedMarginsChange: (PageMargins) -> Unit = {},
    onPagedMarginsChangeFinished: () -> Unit = {},
    onSplitSpreadsChange: (Boolean) -> Unit = {},
    onDetectPagedMargins: () -> Unit = {},
    onResetPageView: () -> Unit = {}
) {
    val tokens = LocalAppThemeTokens.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface
    ) {
        ReaderSettingsSheetContent(
            settings = settings,
            layoutKind = layoutKind,
            isArabicBook = isArabicBook,
            activeBrightnessFollowSystem = activeBrightnessFollowSystem,
            activeManualBrightness = activeManualBrightness,
            isImportingFont = isImportingFont,
            fontImportError = fontImportError,
            onColorModeChange = onColorModeChange,
            onFontChange = onFontChange,
            onSelectCustomFont = onSelectCustomFont,
            onImportCustomFont = onImportCustomFont,
            onRemoveCustomFont = onRemoveCustomFont,
            onDismissFontImportError = onDismissFontImportError,
            onFontSizeChange = onFontSizeChange,
            onFontWeightChange = onFontWeightChange,
            onLineSpacingChange = onLineSpacingChange,
            onMarginsChange = onMarginsChange,
            onParagraphIndentChange = onParagraphIndentChange,
            onParagraphSpacingChange = onParagraphSpacingChange,
            onAlignmentChange = onAlignmentChange,
            onHyphenationChange = onHyphenationChange,
            onPageTurnDirectionChange = onPageTurnDirectionChange,
            onContinuousScrollChange = onContinuousScrollChange,
            onBrightnessFollowSystemChange = onBrightnessFollowSystemChange,
            onManualBrightnessChange = onManualBrightnessChange,
            onOrientationChange = onOrientationChange,
            onKeepScreenOnChange = onKeepScreenOnChange,
            onVolumeKeysTurnPagesChange = onVolumeKeysTurnPagesChange,
            onOpenVoicesAndEngines = onOpenVoicesAndEngines,
            pageView = pageView,
            isRtlPageTurn = isRtlPageTurn,
            onPagedMarginsChange = onPagedMarginsChange,
            onPagedMarginsChangeFinished = onPagedMarginsChangeFinished,
            onSplitSpreadsChange = onSplitSpreadsChange,
            onDetectPagedMargins = onDetectPagedMargins,
            onResetPageView = onResetPageView
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderSettingsSheetContent(
    settings: AppSettings,
    layoutKind: LayoutKind,
    isArabicBook: Boolean,
    activeBrightnessFollowSystem: Boolean,
    activeManualBrightness: Float,
    isImportingFont: Boolean,
    fontImportError: String?,
    onColorModeChange: (ReaderColorMode) -> Unit,
    onFontChange: (ReaderFont) -> Unit,
    onSelectCustomFont: (String) -> Unit,
    onImportCustomFont: (Uri) -> Unit,
    onRemoveCustomFont: (ImportedFont) -> Unit,
    onDismissFontImportError: () -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onFontWeightChange: (ReaderFontWeight) -> Unit,
    onLineSpacingChange: (Float) -> Unit,
    onMarginsChange: (Int, Int) -> Unit,
    onParagraphIndentChange: (Float) -> Unit,
    onParagraphSpacingChange: (Float) -> Unit,
    onAlignmentChange: (ReaderAlignment) -> Unit,
    onHyphenationChange: (Boolean) -> Unit,
    onPageTurnDirectionChange: (PageTurnDirection) -> Unit,
    onContinuousScrollChange: (Boolean) -> Unit,
    onBrightnessFollowSystemChange: (Boolean) -> Unit,
    onManualBrightnessChange: (Float) -> Unit,
    onOrientationChange: (ReaderOrientation) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onVolumeKeysTurnPagesChange: (Boolean) -> Unit,
    onOpenVoicesAndEngines: () -> Unit = {},
    pageView: PageView = PageView(),
    isRtlPageTurn: Boolean = false,
    onPagedMarginsChange: (PageMargins) -> Unit = {},
    onPagedMarginsChangeFinished: () -> Unit = {},
    onSplitSpreadsChange: (Boolean) -> Unit = {},
    onDetectPagedMargins: () -> Unit = {},
    onResetPageView: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportCustomFont(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("reader_settings_sheet"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.reader_settings),
            style = MaterialTheme.typography.titleLarge,
            color = tokens.onSurface
        )

        // Color mode swatches sourced from AppThemeTokens.readerColorModes
        SectionLabel(stringResource(R.string.reader_color_mode))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ReaderColorMode.entries.forEach { mode ->
                val modeTokens = tokens.readerColorModes[mode] ?: mode.toTokens()
                val selected = settings.readerColorMode == mode
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onColorModeChange(mode) }
                        .padding(6.dp)
                        .testTag("reader_color_mode_${mode.storageKey}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(modeTokens.background)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) tokens.primary else tokens.outline,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Aa",
                            style = MaterialTheme.typography.labelMedium,
                            color = modeTokens.text
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = colorModeLabel(mode),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) tokens.primary else tokens.onSurfaceVariant
                    )
                }
            }
        }

        if (layoutKind == LayoutKind.REFLOWABLE) {
            HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))

            // Typeface list + custom font import
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SectionLabel(stringResource(R.string.reader_font_family))
                }
                OutlinedButton(
                    onClick = { fontPickerLauncher.launch(arrayOf("*/*")) },
                    enabled = !isImportingFont,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("import_font_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (isImportingFont) R.string.reader_importing_font
                            else R.string.reader_import_font
                        )
                    )
                }
            }

            if (!fontImportError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("font_import_error")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = fontImportError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissFontImportError,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.action_close),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                settings.importedFonts.forEach { customFont ->
                    val customFamily by produceState<FontFamily>(
                        initialValue = FontFamily.Default,
                        key1 = customFont.id,
                        key2 = customFont.filePath
                    ) {
                        value = withContext(Dispatchers.IO) {
                            customFont.toFontFamily()
                        }
                    }
                    FontPreviewCard(
                        title = customFont.displayName,
                        badge = stringResource(R.string.reader_font_imported_badge),
                        fontFamily = customFamily,
                        selected = settings.activeCustomFontId == customFont.id,
                        onSelect = { onSelectCustomFont(customFont.id) },
                        onRemove = { onRemoveCustomFont(customFont) },
                        cardTag = "reader_custom_font_${customFont.id}",
                        previewTag = "reader_custom_font_preview_${customFont.id}",
                        removeTag = "remove_imported_font_${customFont.id}"
                    )
                }
                ReaderFont.entries.forEach { font ->
                    FontPreviewCard(
                        title = fontDisplayLabel(font),
                        badge = null,
                        fontFamily = font.toFontFamily(),
                        selected = settings.activeCustomFontId == null && settings.readerFont == font,
                        onSelect = { onFontChange(font) },
                        onRemove = null,
                        cardTag = "reader_font_${font.storageKey}",
                        previewTag = "reader_font_preview_${font.storageKey}",
                        removeTag = null
                    )
                }
            }

            // Font weight
            SectionLabel(stringResource(R.string.reader_font_weight))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.fontWeight == ReaderFontWeight.REGULAR,
                    onClick = { onFontWeightChange(ReaderFontWeight.REGULAR) },
                    label = { Text(stringResource(R.string.reader_weight_regular)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_weight_regular")
                )
                FilterChip(
                    selected = settings.fontWeight == ReaderFontWeight.MEDIUM,
                    onClick = { onFontWeightChange(ReaderFontWeight.MEDIUM) },
                    label = { Text(stringResource(R.string.reader_weight_medium)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_weight_medium")
                )
                FilterChip(
                    selected = settings.fontWeight == ReaderFontWeight.BOLD,
                    onClick = { onFontWeightChange(ReaderFontWeight.BOLD) },
                    label = { Text(stringResource(R.string.reader_weight_bold)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_weight_bold")
                )
            }

            // Text size & line spacing
            SectionLabel(stringResource(R.string.reader_font_size, settings.fontSizeSp.roundToInt()))
            Slider(
                value = settings.fontSizeSp,
                onValueChange = onFontSizeChange,
                valueRange = 12f..34f,
                steps = 21,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_font_size_slider")
            )

            SectionLabel(stringResource(R.string.reader_line_spacing, settings.lineSpacing))
            Slider(
                value = settings.lineSpacing,
                onValueChange = onLineSpacingChange,
                valueRange = 1.1f..2.2f,
                steps = 10,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_line_spacing_slider")
            )

            // Page margins (presets + fine horizontal/vertical sliders)
            SectionLabel(stringResource(R.string.reader_margins))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.marginHorizontalDp <= 14 && settings.marginVerticalDp <= 12,
                    onClick = { onMarginsChange(12, 10) },
                    label = { Text(stringResource(R.string.reader_margins_compact)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_margin_compact")
                )
                FilterChip(
                    selected = settings.marginHorizontalDp in 15..24,
                    onClick = { onMarginsChange(20, 16) },
                    label = { Text(stringResource(R.string.reader_margins_balanced)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_margin_balanced")
                )
                FilterChip(
                    selected = settings.marginHorizontalDp >= 25,
                    onClick = { onMarginsChange(32, 24) },
                    label = { Text(stringResource(R.string.reader_margins_wide)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_margin_wide")
                )
            }
            Text(
                text = stringResource(R.string.reader_margins_horizontal, settings.marginHorizontalDp),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.onSurfaceVariant
            )
            Slider(
                value = settings.marginHorizontalDp.toFloat(),
                onValueChange = { h -> onMarginsChange(h.roundToInt(), settings.marginVerticalDp) },
                valueRange = 8f..48f,
                steps = 19,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_margin_horizontal_slider")
            )
            Text(
                text = stringResource(R.string.reader_margins_vertical, settings.marginVerticalDp),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.onSurfaceVariant
            )
            Slider(
                value = settings.marginVerticalDp.toFloat(),
                onValueChange = { v -> onMarginsChange(settings.marginHorizontalDp, v.roundToInt()) },
                valueRange = 8f..48f,
                steps = 19,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_margin_vertical_slider")
            )

            // Paragraph indent & paragraph spacing
            SectionLabel(stringResource(R.string.reader_paragraph_indent, settings.paragraphIndentEm))
            Slider(
                value = settings.paragraphIndentEm,
                onValueChange = onParagraphIndentChange,
                valueRange = 0f..2.0f,
                steps = 19,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_paragraph_indent_slider")
            )

            SectionLabel(stringResource(R.string.reader_paragraph_spacing, settings.paragraphSpacingEm))
            Slider(
                value = settings.paragraphSpacingEm,
                onValueChange = onParagraphSpacingChange,
                valueRange = 0f..1.5f,
                steps = 14,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_paragraph_spacing_slider")
            )

            // Alignment (start / justify)
            val activeAlignment = if (isArabicBook) settings.arabicAlignment else settings.alignment
            SectionLabel(stringResource(R.string.reader_alignment))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = activeAlignment == ReaderAlignment.START,
                    onClick = { onAlignmentChange(ReaderAlignment.START) },
                    label = { Text(stringResource(R.string.reader_align_start)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_align_start")
                )
                FilterChip(
                    selected = activeAlignment == ReaderAlignment.JUSTIFY,
                    onClick = { onAlignmentChange(ReaderAlignment.JUSTIFY) },
                    label = { Text(stringResource(R.string.reader_align_justify)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_align_justify")
                )
            }
            if (isArabicBook) {
                Text(
                    text = stringResource(R.string.reader_alignment_arabic_default),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                    modifier = Modifier.testTag("reader_arabic_alignment_hint")
                )
            }

            // Hyphenation (Latin text only)
            SwitchRow(
                title = stringResource(R.string.reader_hyphenation),
                subtitle = stringResource(R.string.reader_hyphenation_latin_only),
                checked = settings.hyphenation,
                onCheckedChange = onHyphenationChange,
                switchTag = "reader_hyphenation_switch"
            )
        }

        HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))

        // Brightness + extra-dim overlay
        SectionLabel(stringResource(R.string.reader_brightness))
        SwitchRow(
            title = stringResource(R.string.reader_brightness_follow_system),
            subtitle = stringResource(R.string.reader_brightness_swipe_hint),
            checked = activeBrightnessFollowSystem,
            onCheckedChange = onBrightnessFollowSystemChange,
            switchTag = "reader_brightness_follow_system_switch"
        )
        val brightnessLabel = if (activeManualBrightness < 0.02f) {
            val dimPercent = ((-activeManualBrightness + 0.02f) / 0.77f * 100f).roundToInt().coerceIn(1, 100)
            stringResource(R.string.reader_brightness_extra_dim, dimPercent)
        } else {
            val normalPercent = (activeManualBrightness * 100f).roundToInt().coerceIn(2, 100)
            stringResource(R.string.reader_brightness_level, normalPercent)
        }
        Text(
            text = brightnessLabel,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.onSurfaceVariant,
            modifier = Modifier.testTag("reader_brightness_value_label")
        )
        Slider(
            value = activeManualBrightness,
            onValueChange = onManualBrightnessChange,
            valueRange = -0.75f..1.0f,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("reader_brightness_slider")
        )

        HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))

        // Screen orientation
        SectionLabel(stringResource(R.string.reader_orientation))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = settings.readerOrientation == ReaderOrientation.AUTO,
                onClick = { onOrientationChange(ReaderOrientation.AUTO) },
                label = { Text(stringResource(R.string.reader_orientation_auto)) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_orientation_auto")
            )
            FilterChip(
                selected = settings.readerOrientation == ReaderOrientation.PORTRAIT,
                onClick = { onOrientationChange(ReaderOrientation.PORTRAIT) },
                label = { Text(stringResource(R.string.reader_orientation_portrait)) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_orientation_portrait")
            )
            FilterChip(
                selected = settings.readerOrientation == ReaderOrientation.LANDSCAPE,
                onClick = { onOrientationChange(ReaderOrientation.LANDSCAPE) },
                label = { Text(stringResource(R.string.reader_orientation_landscape)) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_orientation_landscape")
            )
            FilterChip(
                selected = settings.readerOrientation == ReaderOrientation.LOCKED,
                onClick = { onOrientationChange(ReaderOrientation.LOCKED) },
                label = { Text(stringResource(R.string.reader_orientation_locked)) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_orientation_locked")
            )
        }

        // Page turn direction
        SectionLabel(stringResource(R.string.reader_page_turn_direction))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.pageTurnDirection == PageTurnDirection.AUTO,
                onClick = { onPageTurnDirectionChange(PageTurnDirection.AUTO) },
                label = { Text(stringResource(R.string.reader_turn_auto)) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_turn_auto")
            )
            FilterChip(
                selected = settings.pageTurnDirection == PageTurnDirection.LTR,
                onClick = { onPageTurnDirectionChange(PageTurnDirection.LTR) },
                label = { Text(stringResource(R.string.reader_turn_ltr)) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_turn_ltr")
            )
            FilterChip(
                selected = settings.pageTurnDirection == PageTurnDirection.RTL,
                onClick = { onPageTurnDirectionChange(PageTurnDirection.RTL) },
                label = { Text(stringResource(R.string.reader_turn_rtl)) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reader_turn_rtl")
            )
        }

        if (layoutKind == LayoutKind.PAGED) {
            Text(
                text = stringResource(R.string.reader_paged_rtl_hint),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.onSurfaceVariant
            )
        }

        // Keep screen on, volume keys, continuous scroll
        SwitchRow(
            title = stringResource(R.string.reader_keep_screen_on),
            subtitle = stringResource(R.string.reader_keep_screen_on_desc),
            checked = settings.keepScreenOn,
            onCheckedChange = onKeepScreenOnChange,
            switchTag = "reader_keep_screen_on_switch"
        )
        SwitchRow(
            title = stringResource(R.string.reader_volume_keys_turn_pages),
            subtitle = stringResource(R.string.reader_volume_keys_turn_pages_desc),
            checked = settings.volumeKeysTurnPages,
            onCheckedChange = onVolumeKeysTurnPagesChange,
            switchTag = "reader_volume_keys_switch"
        )
        SwitchRow(
            title = stringResource(R.string.reader_continuous_scroll),
            subtitle = null,
            checked = settings.continuousScroll,
            onCheckedChange = onContinuousScrollChange,
            switchTag = "reader_continuous_scroll_switch"
        )

        if (layoutKind == LayoutKind.PAGED) {
            HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))
            ReaderPageViewSettings(
                pageView = pageView,
                isRtlPageTurn = isRtlPageTurn,
                onMarginsChange = onPagedMarginsChange,
                onMarginsChangeFinished = onPagedMarginsChangeFinished,
                onSplitSpreadsChange = onSplitSpreadsChange,
                onDetectMargins = onDetectPagedMargins,
                onResetPageView = onResetPageView
            )
        }

        HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
        SectionLabel(stringResource(R.string.settings_read_aloud_section))
        Text(
            text = stringResource(R.string.settings_read_aloud_description),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.onSurfaceVariant
        )
        OutlinedButton(
            onClick = onOpenVoicesAndEngines,
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("reader_settings_voices_engines_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.voices_engines_title),
                color = tokens.primary
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun FontPreviewCard(
    title: String,
    badge: String?,
    fontFamily: FontFamily,
    selected: Boolean,
    onSelect: () -> Unit,
    onRemove: (() -> Unit)?,
    cardTag: String,
    previewTag: String,
    removeTag: String?
) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) tokens.primaryContainer.copy(alpha = 0.55f) else tokens.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) tokens.primary else tokens.outline.copy(alpha = 0.35f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .minimumInteractiveComponentSize()
            .clickable(onClick = onSelect)
            .testTag(cardTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = if (onRemove != null) 4.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (selected) tokens.primary else tokens.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!badge.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = tokens.primary.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = tokens.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.reader_font_preview_sample),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = fontFamily),
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(previewTag)
                )
            }
            if (onRemove != null && removeTag != null) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(removeTag)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.reader_remove_font),
                        tint = tokens.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    val tokens = LocalAppThemeTokens.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = tokens.onSurfaceVariant
    )
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String
) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(switchTag)
        )
    }
}

@Composable
private fun colorModeLabel(mode: ReaderColorMode): String = when (mode) {
    ReaderColorMode.DAY -> stringResource(R.string.reader_color_day)
    ReaderColorMode.NIGHT -> stringResource(R.string.reader_color_night)
    ReaderColorMode.SEPIA -> stringResource(R.string.reader_color_sepia)
    ReaderColorMode.TWILIGHT -> stringResource(R.string.reader_color_twilight)
    ReaderColorMode.CONSOLE -> stringResource(R.string.reader_color_console)
}

private fun fontDisplayLabel(font: ReaderFont): String = when (font) {
    ReaderFont.LITERATA -> "Literata"
    ReaderFont.SOURCE_SERIF_4 -> "Source Serif 4"
    ReaderFont.PLUS_JAKARTA_SANS -> "Plus Jakarta Sans"
    ReaderFont.JETBRAINS_MONO -> "JetBrains Mono"
    ReaderFont.OPEN_DYSLEXIC -> "OpenDyslexic"
    ReaderFont.NOTO_NASKH_ARABIC -> "Noto Naskh Arabic"
    ReaderFont.IBM_PLEX_SANS_ARABIC -> "IBM Plex Sans Arabic"
}
