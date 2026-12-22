package app.bookera.testsupport

import android.os.Looper
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.AndroidUiDispatcher
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.rules.ExternalResource
import org.robolectric.Shadows

/**
 * Finishes the work left on Compose's main dispatcher before Robolectric resets the main looper.
 *
 * [AndroidUiDispatcher] is one object per process and remembers that it has already posted a
 * callback. If the looper is reset before that callback runs, the dispatcher waits for it forever
 * and nothing dispatched to it runs again (paged lists stay empty) in every later test.
 *
 * Must be the outermost rule, so that it runs after the Compose rule disposed the content:
 * `@get:Rule(order = TestRuleOrder.UI_DISPATCHER)`.
 */
class ComposeUiDispatcherRule : ExternalResource() {

    override fun before() = drain("An earlier test left Compose's main dispatcher stuck")

    override fun after() = drain("Compose's main dispatcher did not become idle after the test")

    private fun drain(failure: String) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        // The dispatcher is first-in first-out: when this has run, so has everything before it.
        val marker = CoroutineScope(AndroidUiDispatcher.Main).launch { withFrameNanos { } }
        repeat(MAX_FRAMES) {
            if (marker.isCompleted) return
            looper.idleFor(FRAME)
        }
        check(marker.isCompleted) { failure }
    }

    companion object {
        private const val MAX_FRAMES = 100
        private val FRAME = Duration.ofMillis(16)
    }
}
