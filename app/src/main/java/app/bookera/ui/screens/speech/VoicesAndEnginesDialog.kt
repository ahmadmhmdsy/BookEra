package app.bookera.ui.screens.speech

import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bookera.R
import app.bookera.data.speech.TtsCatalogInspector
import app.bookera.data.speech.TtsEngineSummary
import app.bookera.data.speech.TtsInspectionState
import app.bookera.data.speech.TtsSettingsLauncher
import app.bookera.data.speech.TtsVoiceGroups
import app.bookera.data.speech.TtsVoiceSummary
import app.bookera.data.speech.groupTtsVoices
import app.bookera.ui.screens.reader.TtsVoiceInstallHelper
import app.bookera.ui.theme.JetBrainsMonoFontFamily
import app.bookera.ui.theme.LocalAppThemeTokens

private data class VoiceEngineDirectoryEntry(
    val id: String,
    val nameRes: Int,
    val packageName: String,
    val metaRes: Int,
    val detailsRes: Int,
    val networkRes: Int,
    val linkLabelRes: Int,
    val url: String
)

private val voiceEngineDirectory = listOf(
    VoiceEngineDirectoryEntry(
        id = "google",
        nameRes = R.string.voices_engines_google_name,
        packageName = "com.google.android.tts",
        metaRes = R.string.voices_engines_google_meta,
        detailsRes = R.string.voices_engines_google_details,
        networkRes = R.string.voices_engines_google_network,
        linkLabelRes = R.string.voices_engines_open_google_play,
        url = "https://play.google.com/store/apps/details?id=com.google.android.tts"
    ),
    VoiceEngineDirectoryEntry(
        id = "espeak",
        nameRes = R.string.voices_engines_espeak_name,
        packageName = "com.reecedunn.espeak",
        metaRes = R.string.voices_engines_espeak_meta,
        detailsRes = R.string.voices_engines_espeak_details,
        networkRes = R.string.voices_engines_espeak_network,
        linkLabelRes = R.string.voices_engines_open_fdroid,
        url = "https://f-droid.org/packages/com.reecedunn.espeak/"
    ),
    VoiceEngineDirectoryEntry(
        id = "sherpa",
        nameRes = R.string.voices_engines_sherpa_name,
        packageName = "org.woheller69.ttsengine",
        metaRes = R.string.voices_engines_sherpa_meta,
        detailsRes = R.string.voices_engines_sherpa_details,
        networkRes = R.string.voices_engines_sherpa_network,
        linkLabelRes = R.string.voices_engines_open_fdroid,
        url = "https://f-droid.org/packages/org.woheller69.ttsengine/"
    )
)

/**
 * Self-contained Voices & engines dialog. It inspects the system TextToSpeech
 * service while open and shuts that connection down on dismiss. It never starts
 * a network request itself: settings, voice-data installers, and web pages open
 * only when the user taps one of the buttons.
 */
@Composable
fun VoicesAndEnginesDialog(onDismiss: () -> Unit) {
    val tokens = LocalAppThemeTokens.current
    val context = LocalContext.current
    val resources = LocalResources.current
    var inspection by remember { mutableStateOf(TtsInspectionState()) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val inspector = TtsCatalogInspector(context.applicationContext)
        inspector.inspect(
            onResult = { state -> inspection = state },
            onError = { inspection = TtsInspectionState(isLoading = false) }
        )
        onDispose { inspector.shutdown() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            val dialogHeight = minOf(maxHeight, 720.dp)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = tokens.surface,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .height(dialogHeight)
            ) {
                VoicesAndEnginesDialogContent(
                    state = inspection,
                    actionFeedback = actionFeedback,
                    onDismiss = onDismiss,
                    onOpenSystemTtsSettings = {
                        actionFeedback = null
                        if (!TtsSettingsLauncher.launchSystemTtsSettings(context)) {
                            actionFeedback = resources.getString(R.string.voices_engines_open_settings_failed)
                        }
                    },
                    onInstallVoiceData = {
                        actionFeedback = null
                        if (!TtsVoiceInstallHelper.launchInstallTtsData(context)) {
                            actionFeedback = resources.getString(R.string.tts_missing_voice_unavailable)
                        }
                    },
                    onOpenLink = { url ->
                        actionFeedback = null
                        if (!TtsSettingsLauncher.launchExternalLink(context, url)) {
                            actionFeedback = resources.getString(R.string.voices_engines_open_link_failed)
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoicesAndEnginesDialogContent(
    state: TtsInspectionState,
    actionFeedback: String?,
    onDismiss: () -> Unit,
    onOpenSystemTtsSettings: () -> Unit,
    onInstallVoiceData: () -> Unit,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("voices_engines_dialog")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.voices_engines_title),
                style = MaterialTheme.typography.titleLarge,
                color = tokens.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .testTag("voices_engines_title")
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("voices_engines_close_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = tokens.onSurfaceVariant
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("voices_engines_scroll"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.voices_engines_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant,
                modifier = Modifier.testTag("voices_engines_intro")
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenSystemTtsSettings,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.primary,
                        contentColor = tokens.onPrimary
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voices_engines_system_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.voices_engines_open_system_settings))
                }
                OutlinedButton(
                    onClick = onInstallVoiceData,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voices_engines_install_data_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        tint = tokens.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.voices_engines_install_voice_data),
                        color = tokens.primary
                    )
                }
            }

            when {
                state.isLoading -> LoadingSection()
                state.initStatusCode != TextToSpeech.SUCCESS -> InspectionFailedSection()
                else -> {
                    EngineSection(state)
                    VoiceSection(state)
                }
            }

            ThirdPartySection(onOpenLink = onOpenLink)
            Spacer(modifier = Modifier.height(4.dp))
        }

        if (actionFeedback != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tokens.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 14.dp)
            ) {
                Text(
                    text = actionFeedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("voices_engines_action_feedback")
                )
            }
        }
    }
}

@Composable
private fun LoadingSection() {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voices_engines_loading"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = tokens.primary
        )
        Text(
            text = stringResource(R.string.voices_engines_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurfaceVariant
        )
    }
}

@Composable
private fun InspectionFailedSection() {
    val tokens = LocalAppThemeTokens.current
    Text(
        text = stringResource(R.string.voices_engines_inspection_failed),
        style = MaterialTheme.typography.bodyMedium,
        color = tokens.onSurfaceVariant,
        modifier = Modifier.testTag("voices_engines_inspection_failed")
    )
}

@Composable
private fun EngineSection(state: TtsInspectionState) {
    val tokens = LocalAppThemeTokens.current
    val currentPackage = state.currentEnginePackage
        ?: state.engines.firstOrNull { it.isDefault }?.packageName
    val currentEngine = state.engines.firstOrNull { it.packageName == currentPackage }

    DirectorySectionLabel(
        text = stringResource(R.string.voices_engines_current_engine),
        tag = "voices_engines_current_engine_label"
    )
    if (currentPackage != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voices_engines_current_engine")
        ) {
            Text(
                text = currentEngine?.label?.takeIf { it.isNotBlank() } ?: currentPackage,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.onSurface,
                modifier = Modifier.testTag("voices_engines_current_engine_value")
            )
            Text(
                text = currentPackage,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = tokens.onSurfaceVariant,
                modifier = Modifier.testTag("voices_engines_current_engine_package")
            )
        }
    } else {
        Text(
            text = stringResource(R.string.voices_engines_no_current_engine),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurfaceVariant,
            modifier = Modifier.testTag("voices_engines_no_current_engine")
        )
    }

    if (state.engines.size > 1) {
        DirectorySectionLabel(
            text = stringResource(R.string.voices_engines_installed_engines, state.engines.size),
            tag = "voices_engines_installed_engines_label"
        )
        state.engines.forEach { engine ->
            EngineRow(engine)
        }
    }
    Text(
        text = stringResource(R.string.voices_engines_engine_switch_hint),
        style = MaterialTheme.typography.bodySmall,
        color = tokens.onSurfaceVariant
    )
}

@Composable
private fun EngineRow(engine: TtsEngineSummary) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voices_engines_engine_row_${engine.packageName}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = engine.label,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = engine.packageName,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = tokens.onSurfaceVariant
            )
        }
        if (engine.isDefault) {
            DirectoryBadge(
                text = stringResource(R.string.voices_engines_default_badge),
                containerColor = tokens.primaryContainer,
                contentColor = tokens.onPrimaryContainer
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceSection(state: TtsInspectionState) {
    val tokens = LocalAppThemeTokens.current
    val groups: TtsVoiceGroups = remember(state.voices) { groupTtsVoices(state.voices) }

    DirectorySectionLabel(
        text = stringResource(R.string.voices_engines_voices_title, groups.totalCount),
        tag = "voices_engines_voices_label"
    )
    if (groups.totalCount == 0) {
        Text(
            text = stringResource(R.string.voices_engines_no_voices),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurfaceVariant,
            modifier = Modifier.testTag("voices_engines_no_voices")
        )
        return
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DirectoryBadge(
            text = stringResource(R.string.voices_engines_count_local, groups.localCount),
            containerColor = tokens.primaryContainer,
            contentColor = tokens.onPrimaryContainer,
            modifier = Modifier.testTag("voices_engines_count_local")
        )
        DirectoryBadge(
            text = stringResource(R.string.voices_engines_count_arabic, groups.arabicVoices.size),
            containerColor = tokens.primaryContainer,
            contentColor = tokens.onPrimaryContainer,
            modifier = Modifier.testTag("voices_engines_count_arabic")
        )
        DirectoryBadge(
            text = stringResource(R.string.voices_engines_count_network, groups.networkCount),
            containerColor = tokens.surfaceVariant,
            contentColor = tokens.onSurfaceVariant,
            modifier = Modifier.testTag("voices_engines_count_network")
        )
    }
    Text(
        text = stringResource(R.string.voices_engines_local_only_note),
        style = MaterialTheme.typography.bodySmall,
        color = tokens.onSurfaceVariant,
        modifier = Modifier.testTag("voices_engines_local_only_note")
    )

    DirectorySectionLabel(
        text = stringResource(R.string.voices_engines_arabic_voices, groups.arabicVoices.size),
        tag = "voices_engines_arabic_label"
    )
    if (groups.arabicVoices.isEmpty()) {
        Text(
            text = stringResource(R.string.voices_engines_no_arabic_voices),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.onSurfaceVariant,
            modifier = Modifier.testTag("voices_engines_no_arabic_voices")
        )
    } else {
        groups.arabicVoices.forEach { voice -> VoiceRow(voice) }
    }

    if (groups.otherLocalVoices.isNotEmpty()) {
        CollapsibleVoiceGroup(
            label = stringResource(
                R.string.voices_engines_other_local_voices,
                groups.otherLocalVoices.size
            ),
            labelTag = "voices_engines_other_local_label",
            toggleTag = "voices_engines_other_local_toggle",
            voices = groups.otherLocalVoices
        )
    }

    if (groups.otherNetworkVoices.isNotEmpty()) {
        CollapsibleVoiceGroup(
            label = stringResource(
                R.string.voices_engines_other_network_voices,
                groups.otherNetworkVoices.size
            ),
            labelTag = "voices_engines_other_network_label",
            toggleTag = "voices_engines_other_network_toggle",
            voices = groups.otherNetworkVoices
        )
    }
}

@Composable
private fun CollapsibleVoiceGroup(
    label: String,
    labelTag: String,
    toggleTag: String,
    voices: List<TtsVoiceSummary>
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    VoiceGroupHeader(
        label = label,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        labelTag = labelTag,
        toggleTag = toggleTag
    )
    if (expanded) {
        voices.forEach { voice -> VoiceRow(voice) }
    }
}

@Composable
private fun VoiceGroupHeader(
    label: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    labelTag: String,
    toggleTag: String
) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = tokens.onSurface,
            modifier = Modifier
                .weight(1f)
                .testTag(labelTag)
        )
        TextButton(
            onClick = onToggle,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(toggleTag)
        ) {
            Text(
                text = stringResource(
                    if (expanded) R.string.voices_engines_hide_voices
                    else R.string.voices_engines_show_voices
                ),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.primary
            )
            Spacer(modifier = Modifier.width(2.dp))
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun VoiceRow(voice: TtsVoiceSummary) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = voice.name,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = voice.languageTag.ifBlank {
                    stringResource(R.string.voices_engines_unknown_language)
                },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = tokens.onSurfaceVariant
            )
        }
        if (voice.networkRequired) {
            DirectoryBadge(
                text = stringResource(R.string.voices_engines_badge_network),
                containerColor = tokens.surfaceVariant,
                contentColor = tokens.onSurfaceVariant
            )
        } else {
            DirectoryBadge(
                text = stringResource(R.string.voices_engines_badge_local),
                containerColor = tokens.primaryContainer,
                contentColor = tokens.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun ThirdPartySection(onOpenLink: (String) -> Unit) {
    val tokens = LocalAppThemeTokens.current
    DirectorySectionLabel(
        text = stringResource(R.string.voices_engines_third_party_title),
        tag = "voices_engines_third_party_label"
    )
    Text(
        text = stringResource(R.string.voices_engines_third_party_note),
        style = MaterialTheme.typography.bodyMedium,
        color = tokens.onSurface,
        modifier = Modifier.testTag("voices_engines_disclaimer")
    )
    Text(
        text = stringResource(R.string.voices_engines_links_note),
        style = MaterialTheme.typography.bodySmall,
        color = tokens.onSurfaceVariant
    )

    voiceEngineDirectory.forEach { entry ->
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = tokens.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voices_engines_entry_${entry.id}")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(entry.nameRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.onSurface
                )
                Text(
                    text = entry.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = tokens.onSurfaceVariant
                )
                Text(
                    text = stringResource(entry.metaRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant
                )
                Text(
                    text = stringResource(entry.detailsRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurface
                )
                Text(
                    text = stringResource(entry.networkRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { onOpenLink(entry.url) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voices_engines_link_${entry.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        tint = tokens.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(entry.linkLabelRes),
                        color = tokens.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectorySectionLabel(text: String, tag: String) {
    val tokens = LocalAppThemeTokens.current
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = tokens.onSurface,
        modifier = Modifier.testTag(tag)
    )
}

@Composable
private fun DirectoryBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
