package app.bookera.ui.screens.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.bookera.R
import app.bookera.data.speech.TtsEngineSummary
import app.bookera.data.speech.TtsInspectionState
import app.bookera.data.speech.TtsVoiceSummary
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.ui.theme.BookEraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoicesAndEnginesDialogTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun loadedState() = TtsInspectionState(
        isLoading = false,
        engines = listOf(
            TtsEngineSummary("Google Text-to-Speech", "com.google.android.tts", isDefault = true),
            TtsEngineSummary("eSpeak NG", "com.reecedunn.espeak", isDefault = false)
        ),
        voices = listOf(
            TtsVoiceSummary("Arabic local", "ar-EG", networkRequired = false),
            TtsVoiceSummary("Arabic network", "ar-SA", networkRequired = true),
            TtsVoiceSummary("English local", "en-US", networkRequired = false),
            TtsVoiceSummary("French network", "fr-FR", networkRequired = true)
        ),
        currentEnginePackage = "com.google.android.tts",
        initStatusCode = TextToSpeech.SUCCESS
    )

    private fun setContent(
        state: TtsInspectionState,
        actionFeedback: String? = null,
        onDismiss: () -> Unit = {},
        onOpenSystemTtsSettings: () -> Unit = {},
        onInstallVoiceData: () -> Unit = {},
        onOpenLink: (String) -> Unit = {}
    ) {
        composeRule.setContent {
            BookEraTheme {
                VoicesAndEnginesDialogContent(
                    state = state,
                    actionFeedback = actionFeedback,
                    onDismiss = onDismiss,
                    onOpenSystemTtsSettings = onOpenSystemTtsSettings,
                    onInstallVoiceData = onInstallVoiceData,
                    onOpenLink = onOpenLink
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `content shows current engine, voice counts and groups, and third-party directory`() {
        setContent(loadedState())

        composeRule.onNodeWithTag("voices_engines_title")
            .assertTextEquals(context.getString(R.string.voices_engines_title))
        composeRule.onNodeWithTag("voices_engines_intro").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_system_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_install_data_button").assertIsDisplayed()

        composeRule.onNodeWithTag("voices_engines_current_engine_label").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_current_engine_value")
            .assertTextEquals("Google Text-to-Speech")
        composeRule.onNodeWithTag("voices_engines_current_engine_package")
            .assertTextEquals("com.google.android.tts")
        composeRule.onNodeWithTag("voices_engines_installed_engines_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_installed_engines, 2))
        composeRule.onNodeWithTag("voices_engines_engine_row_com.reecedunn.espeak")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("voices_engines_voices_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_voices_title, 4))
        composeRule.onNodeWithTag("voices_engines_count_local")
            .assertTextEquals(context.getString(R.string.voices_engines_count_local, 2))
        composeRule.onNodeWithTag("voices_engines_count_arabic")
            .assertTextEquals(context.getString(R.string.voices_engines_count_arabic, 2))
        composeRule.onNodeWithTag("voices_engines_count_network")
            .assertTextEquals(context.getString(R.string.voices_engines_count_network, 2))
        composeRule.onNodeWithTag("voices_engines_local_only_note")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("voices_engines_arabic_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_arabic_voices, 2))
        composeRule.onNodeWithText("Arabic local").assertExists()
        composeRule.onNodeWithText("Arabic network").assertExists()
        composeRule.onAllNodesWithText(context.getString(R.string.voices_engines_badge_local))
            .assertCountEquals(1)
        composeRule.onAllNodesWithText(context.getString(R.string.voices_engines_badge_network))
            .assertCountEquals(1)
        composeRule.onNodeWithTag("voices_engines_other_local_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_other_local_voices, 1))
        composeRule.onNodeWithText("English local").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_other_local_toggle")
            .assertTextEquals(context.getString(R.string.voices_engines_show_voices))
            .performClick()
            .assertTextEquals(context.getString(R.string.voices_engines_hide_voices))
        composeRule.onNodeWithText("English local").assertExists()
        composeRule.onAllNodesWithText(context.getString(R.string.voices_engines_badge_local))
            .assertCountEquals(2)
        composeRule.onNodeWithTag("voices_engines_other_network_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_other_network_voices, 1))
        composeRule.onNodeWithText("French network").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_other_network_toggle")
            .assertTextEquals(context.getString(R.string.voices_engines_show_voices))
            .performClick()
            .assertTextEquals(context.getString(R.string.voices_engines_hide_voices))
        composeRule.onNodeWithText("French network").assertExists()
        composeRule.onAllNodesWithText(context.getString(R.string.voices_engines_badge_network))
            .assertCountEquals(2)

        composeRule.onNodeWithTag("voices_engines_third_party_label")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_disclaimer")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_third_party_note))
        composeRule.onNodeWithTag("voices_engines_entry_google").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_entry_espeak").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_entry_sherpa").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.voices_engines_espeak_details))
            .assertExists()
    }

    @Test
    fun `other voice groups start collapsed and toggle independently`() {
        setContent(loadedState())

        composeRule.onNodeWithTag("voices_engines_other_local_toggle")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_other_network_toggle")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("English local").assertDoesNotExist()
        composeRule.onNodeWithText("French network").assertDoesNotExist()
        composeRule.onAllNodesWithText(context.getString(R.string.voices_engines_show_voices))
            .assertCountEquals(2)

        composeRule.onNodeWithTag("voices_engines_other_local_toggle").performClick()
        composeRule.onNodeWithText("English local").assertExists()
        composeRule.onNodeWithText("French network").assertDoesNotExist()
        composeRule.onAllNodesWithText(context.getString(R.string.voices_engines_show_voices))
            .assertCountEquals(1)

        composeRule.onNodeWithTag("voices_engines_other_network_toggle")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("French network").assertExists()
        composeRule.onAllNodesWithText(context.getString(R.string.voices_engines_hide_voices))
            .assertCountEquals(2)

        composeRule.onNodeWithTag("voices_engines_other_local_toggle")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("English local").assertDoesNotExist()
        composeRule.onNodeWithText("French network").assertExists()
    }

    @Test
    fun `content explains when the engine reports no Arabic voices`() {
        setContent(
            TtsInspectionState(
                isLoading = false,
                engines = listOf(
                    TtsEngineSummary("Google Text-to-Speech", "com.google.android.tts", isDefault = true)
                ),
                voices = listOf(
                    TtsVoiceSummary("English local", "en-US", networkRequired = false)
                ),
                currentEnginePackage = "com.google.android.tts",
                initStatusCode = TextToSpeech.SUCCESS
            )
        )

        composeRule.onNodeWithTag("voices_engines_voices_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_voices_title, 1))
        composeRule.onNodeWithTag("voices_engines_count_local")
            .assertTextEquals(context.getString(R.string.voices_engines_count_local, 1))
        composeRule.onNodeWithTag("voices_engines_count_arabic")
            .assertTextEquals(context.getString(R.string.voices_engines_count_arabic, 0))
        composeRule.onNodeWithTag("voices_engines_count_network")
            .assertTextEquals(context.getString(R.string.voices_engines_count_network, 0))
        composeRule.onNodeWithTag("voices_engines_arabic_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_arabic_voices, 0))
        composeRule.onNodeWithTag("voices_engines_no_arabic_voices")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_no_arabic_voices))
        composeRule.onNodeWithTag("voices_engines_other_local_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_other_local_voices, 1))
        composeRule.onNodeWithTag("voices_engines_other_network_label").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_no_voices").assertDoesNotExist()
    }

    @Test
    fun `content stays usable while inspection is loading`() {
        setContent(TtsInspectionState())

        composeRule.onNodeWithTag("voices_engines_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_system_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_install_data_button").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_current_engine_value").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_voices_label").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_third_party_label").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `content reports a failed inspection and keeps settings and directory available`() {
        setContent(
            TtsInspectionState(
                isLoading = false,
                initStatusCode = TextToSpeech.ERROR
            )
        )

        composeRule.onNodeWithTag("voices_engines_inspection_failed")
            .assertTextEquals(context.getString(R.string.voices_engines_inspection_failed))
        composeRule.onNodeWithTag("voices_engines_loading").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_system_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_install_data_button").assertIsDisplayed()
        composeRule.onNodeWithTag("voices_engines_voices_label").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_third_party_label").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `content handles an engine that reports no current engine or voices`() {
        setContent(
            TtsInspectionState(
                isLoading = false,
                initStatusCode = TextToSpeech.SUCCESS
            )
        )

        composeRule.onNodeWithTag("voices_engines_no_current_engine")
            .assertTextEquals(context.getString(R.string.voices_engines_no_current_engine))
        composeRule.onNodeWithTag("voices_engines_installed_engines_label").assertDoesNotExist()
        composeRule.onNodeWithTag("voices_engines_voices_label")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_voices_title, 0))
        composeRule.onNodeWithTag("voices_engines_no_voices")
            .performScrollTo()
            .assertTextEquals(context.getString(R.string.voices_engines_no_voices))
        composeRule.onNodeWithTag("voices_engines_no_arabic_voices").assertDoesNotExist()
    }

    @Test
    fun `content invokes close, settings, install, and link callbacks`() {
        var dismissed = 0
        var settingsOpened = 0
        var installRequested = 0
        val openedLinks = mutableListOf<String>()

        setContent(
            state = loadedState(),
            onDismiss = { dismissed++ },
            onOpenSystemTtsSettings = { settingsOpened++ },
            onInstallVoiceData = { installRequested++ },
            onOpenLink = { openedLinks += it }
        )

        composeRule.onNodeWithTag("voices_engines_system_settings_button").performClick()
        composeRule.onNodeWithTag("voices_engines_install_data_button").performClick()
        composeRule.onNodeWithTag("voices_engines_close_button").performClick()
        assertEquals(1, settingsOpened)
        assertEquals(1, installRequested)
        assertEquals(1, dismissed)

        composeRule.onNodeWithTag("voices_engines_link_google").performScrollTo().performClick()
        composeRule.onNodeWithTag("voices_engines_link_espeak").performScrollTo().performClick()
        composeRule.onNodeWithTag("voices_engines_link_sherpa").performScrollTo().performClick()
        assertEquals(
            listOf(
                "https://play.google.com/store/apps/details?id=com.google.android.tts",
                "https://f-droid.org/packages/com.reecedunn.espeak/",
                "https://f-droid.org/packages/org.woheller69.ttsengine/"
            ),
            openedLinks
        )
    }

    @Test
    fun `content keeps action feedback visible below the scrolling body`() {
        val feedback = context.getString(R.string.voices_engines_open_link_failed)
        setContent(loadedState(), actionFeedback = feedback)

        composeRule.onNodeWithTag("voices_engines_action_feedback")
            .assertIsDisplayed()
            .assertTextEquals(feedback)
        composeRule.onNodeWithTag("voices_engines_link_sherpa").performScrollTo()
        composeRule.onNodeWithTag("voices_engines_action_feedback").assertIsDisplayed()
    }
}
