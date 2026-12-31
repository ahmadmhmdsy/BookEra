package app.bookera.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bookera.core.contracts.SpeechState
import app.bookera.data.speech.SleepTimerMode
import app.bookera.data.speech.SpeechSessionState
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.R
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun ReaderSpeechMiniPlayer(
    sessionState: SpeechSessionState,
    speechState: SpeechState,
    onPlayPause: () -> Unit,
    onPreviousSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onStop: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSleepTimerSelect: (SleepTimerMode) -> Unit,
    onOpenVoicesAndEngines: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val largeFont = LocalDensity.current.fontScale >= 1.5f
    var showAudioTuning by remember { mutableStateOf(false) }
    var showSleepMenu by remember { mutableStateOf(false) }

    var sliderSpeed by remember(sessionState.speechRate) { mutableFloatStateOf(sessionState.speechRate) }
    var sliderPitch by remember(sessionState.pitch) { mutableFloatStateOf(sessionState.pitch) }

    val isPlaying = sessionState.isPlaying || (!sessionState.isActive && speechState.isSpeaking)
    val totalSentences = sessionState.sentences.size
    val currentSentenceNum = (sessionState.currentSentenceIndex + 1).coerceAtLeast(1)
    val speakFailedMessage = stringResource(R.string.tts_speak_failed)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = tokens.surface.copy(alpha = 0.97f),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .testTag("reader_tts_mini_player")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header row: status, active sentence snippet, language chip, sentence counter
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = null,
                    tint = tokens.primary,
                    modifier = Modifier.size(18.dp)
                )
                val captionText = sessionState.currentSentence?.text
                    ?: if (isPlaying) {
                        stringResource(R.string.reader_read_aloud_playing)
                    } else {
                        stringResource(R.string.reader_read_aloud_paused)
                    }
                Text(
                    text = captionText,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_tts_sentence_preview")
                )

                sessionState.activeVoiceLocale?.language?.takeIf { it.isNotBlank() }?.let { lang ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tokens.primaryContainer,
                        modifier = Modifier.testTag("reader_tts_voice_lang_badge")
                    ) {
                        Text(
                            text = lang.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (totalSentences > 0) {
                    Text(
                        text = stringResource(
                            R.string.reader_tts_sentence_counter,
                            currentSentenceNum.coerceAtMost(totalSentences),
                            totalSentences
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.onSurfaceVariant,
                        modifier = Modifier.testTag("reader_tts_sentence_counter")
                    )
                }
            }

            if (speechState.error == "speak_failed" || sessionState.error == "speak_failed") {
                Text(
                    text = speakFailedMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("reader_tts_error")
                )
            }

            // Expandable Speed & Pitch tuning drawer
            AnimatedVisibility(visible = showAudioTuning) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 4.dp)
                        .testTag("reader_tts_tuning_panel"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))
                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = stringResource(R.string.reader_tts_speed_label, sliderSpeed),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { preset ->
                            FilterChip(
                                selected = kotlin.math.abs(sessionState.speechRate - preset) < 0.04f,
                                onClick = {
                                    sliderSpeed = preset
                                    onSpeedChange(preset)
                                },
                                label = {
                                    Text(
                                        text = if (preset == 1.0f || preset == 2.0f) {
                                            "${preset.toInt()}x"
                                        } else {
                                            "${preset}x"
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_tts_speed_preset_${preset}")
                            )
                        }
                    }
                    Slider(
                        value = sliderSpeed,
                        onValueChange = { sliderSpeed = ((it * 20f).roundToInt() / 20f).coerceIn(0.5f, 2.0f) },
                        onValueChangeFinished = { onSpeedChange(sliderSpeed) },
                        valueRange = 0.5f..2.0f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reader_tts_speed_slider")
                    )

                    Text(
                        text = stringResource(R.string.reader_tts_pitch_label, sliderPitch),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.onSurface
                    )
                    Slider(
                        value = sliderPitch,
                        onValueChange = { sliderPitch = ((it * 20f).roundToInt() / 20f).coerceIn(0.5f, 2.0f) },
                        onValueChangeFinished = { onPitchChange(sliderPitch) },
                        valueRange = 0.5f..2.0f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reader_tts_pitch_slider")
                    )
                    TextButton(
                        onClick = onOpenVoicesAndEngines,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("reader_tts_voices_engines_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = null,
                            tint = tokens.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.voices_engines_title),
                            color = tokens.primary
                        )
                    }
                    HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))
                }
            }

            // Primary transport row. At 200% font scale the speed label makes both groups
            // wider than a phone; stack them instead of squeezing or clipping controls.
            val transportControls: @Composable () -> Unit = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onPreviousSentence,
                        enabled = totalSentences == 0 || sessionState.currentSentenceIndex > 0,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_tts_prev_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipPrevious,
                            contentDescription = stringResource(R.string.reader_tts_previous_sentence),
                            tint = tokens.onSurface
                        )
                    }

                    FilledIconButton(
                        onClick = onPlayPause,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = tokens.primary,
                            contentColor = tokens.onPrimary
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_tts_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.reader_tts_pause else R.string.reader_tts_play
                            )
                        )
                    }

                    IconButton(
                        onClick = onNextSentence,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_tts_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = stringResource(R.string.reader_tts_next_sentence),
                            tint = tokens.onSurface
                        )
                    }
                }
            }
            val auxiliaryControls: @Composable () -> Unit = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    TextButton(
                        onClick = { showAudioTuning = !showAudioTuning },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_tts_tune_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.reader_tts_tune),
                            tint = if (showAudioTuning) tokens.primary else tokens.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.reader_tts_speed_chip, sessionState.speechRate),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (showAudioTuning) tokens.primary else tokens.onSurface
                        )
                    }

                    Box {
                        val timerActive = sessionState.sleepTimerMode != SleepTimerMode.OFF
                        TextButton(
                            onClick = { showSleepMenu = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_tts_sleep_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Bedtime,
                                contentDescription = stringResource(R.string.reader_tts_sleep_timer),
                                tint = if (timerActive) tokens.primary else tokens.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            if (timerActive) {
                                Spacer(modifier = Modifier.width(4.dp))
                                val badgeText = when (sessionState.sleepTimerMode) {
                                    SleepTimerMode.END_OF_CHAPTER ->
                                        stringResource(R.string.reader_tts_sleep_chapter_badge)
                                    else -> {
                                        val mins = ceil(sessionState.sleepTimerRemainingMs / 60_000.0)
                                            .toInt()
                                            .coerceAtLeast(1)
                                        stringResource(R.string.reader_tts_sleep_remaining_min, mins)
                                    }
                                }
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.primary
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showSleepMenu,
                            onDismissRequest = { showSleepMenu = false },
                            modifier = Modifier.testTag("reader_tts_sleep_menu")
                        ) {
                            SleepTimerOptionRow(
                                label = stringResource(R.string.reader_tts_sleep_off),
                                selected = sessionState.sleepTimerMode == SleepTimerMode.OFF,
                                testTag = "reader_tts_sleep_option_off",
                                onClick = {
                                    showSleepMenu = false
                                    onSleepTimerSelect(SleepTimerMode.OFF)
                                }
                            )
                            SleepTimerOptionRow(
                                label = stringResource(R.string.reader_tts_sleep_15m),
                                selected = sessionState.sleepTimerMode == SleepTimerMode.MINUTES_15,
                                testTag = "reader_tts_sleep_option_15m",
                                onClick = {
                                    showSleepMenu = false
                                    onSleepTimerSelect(SleepTimerMode.MINUTES_15)
                                }
                            )
                            SleepTimerOptionRow(
                                label = stringResource(R.string.reader_tts_sleep_30m),
                                selected = sessionState.sleepTimerMode == SleepTimerMode.MINUTES_30,
                                testTag = "reader_tts_sleep_option_30m",
                                onClick = {
                                    showSleepMenu = false
                                    onSleepTimerSelect(SleepTimerMode.MINUTES_30)
                                }
                            )
                            SleepTimerOptionRow(
                                label = stringResource(R.string.reader_tts_sleep_60m),
                                selected = sessionState.sleepTimerMode == SleepTimerMode.MINUTES_60,
                                testTag = "reader_tts_sleep_option_60m",
                                onClick = {
                                    showSleepMenu = false
                                    onSleepTimerSelect(SleepTimerMode.MINUTES_60)
                                }
                            )
                            SleepTimerOptionRow(
                                label = stringResource(R.string.reader_tts_sleep_end_chapter),
                                selected = sessionState.sleepTimerMode == SleepTimerMode.END_OF_CHAPTER,
                                testTag = "reader_tts_sleep_option_chapter",
                                onClick = {
                                    showSleepMenu = false
                                    onSleepTimerSelect(SleepTimerMode.END_OF_CHAPTER)
                                }
                            )
                        }
                    }

                    IconButton(
                        onClick = onStop,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_tts_stop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Stop,
                            contentDescription = stringResource(R.string.reader_read_aloud_stop),
                            tint = tokens.onSurfaceVariant
                        )
                    }
                }
            }
            if (largeFont) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    transportControls()
                    auxiliaryControls()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    transportControls()
                    auxiliaryControls()
                }
            }
        }
    }
}

@Composable
private fun SleepTimerOptionRow(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = tokens.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            null
        },
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsVoiceMissingSheet(
    missingLocale: Locale,
    onInstallVoiceData: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val languageLabel = remember(missingLocale) {
        missingLocale.getDisplayLanguage(Locale.getDefault())
            .takeIf { it.isNotBlank() }
            ?: missingLocale.toLanguageTag()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        modifier = Modifier.testTag("tts_missing_voice_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = null,
                    tint = tokens.primary,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = stringResource(R.string.tts_missing_voice_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.onSurface
                )
            }

            HorizontalDivider(color = tokens.outline.copy(alpha = 0.3f))

            Text(
                text = stringResource(R.string.tts_missing_voice_body, languageLabel),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurface,
                modifier = Modifier.testTag("tts_missing_voice_body")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tts_dismiss_voice_button")
                ) {
                    Text(stringResource(R.string.tts_missing_voice_dismiss))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onInstallVoiceData,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.primary,
                        contentColor = tokens.onPrimary
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tts_install_voice_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.tts_missing_voice_install))
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

object TtsVoiceInstallHelper {
    fun createInstallTtsDataIntent(): Intent =
        Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun launchInstallTtsData(context: Context): Boolean {
        val intent = createInstallTtsDataIntent()
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
