package app.bookera.ui.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.ui.screens.reader.ReaderPasswordCard
import app.bookera.ui.theme.BookEraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ReaderPasswordCardTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule
    val composeRule = createComposeRule()

    /** A fast check goes from "needed" to "wrong" without a frame in between, so the card stays. */
    @Test
    fun `a second attempt does not contain the wrong password when the card stays on screen`() {
        val attempts = mutableListOf<String>()
        var wrongPassword by mutableStateOf(false)
        composeRule.setContent {
            BookEraTheme {
                ReaderPasswordCard(
                    wrongPassword = wrongPassword,
                    onSubmit = {
                        attempts += it
                        wrongPassword = true
                    },
                    onBackToLibrary = {}
                )
            }
        }

        composeRule.onNodeWithTag("reader_password_input").performTextInput("guess")
        composeRule.onNodeWithTag("reader_password_submit").performClick()
        composeRule.onNodeWithTag("reader_password_wrong", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("reader_password_submit").assertIsNotEnabled()

        composeRule.onNodeWithTag("reader_password_input").performTextInput("secret")
        composeRule.onNodeWithTag("reader_password_submit").performClick()

        composeRule.runOnIdle { assertEquals(listOf("guess", "secret"), attempts) }
    }
}
