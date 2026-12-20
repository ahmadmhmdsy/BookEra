package app.bookera.testsupport

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.text.TextLayoutResult

/**
 * Compose 1.7's ui-test artifact does not expose getTextLayoutResult() as a Kotlin helper,
 * so invoke the GetTextLayoutResult semantics action directly.
 */
fun SemanticsNodeInteraction.textLayoutResult(): TextLayoutResult {
    val results = mutableListOf<TextLayoutResult>()
    val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
    val handled = action.action?.invoke(results) ?: false
    check(handled) { "Node does not expose the GetTextLayoutResult semantics action" }
    return results.first()
}
