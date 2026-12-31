package app.bookera

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityPendingIntentTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        // The Activity runs against the real application container.
        closeWhenIdle((context.applicationContext as BookEraApplication).container)
    }

    private lateinit var context: Context
    private val uri = Uri.parse("content://bookera.test/slow.txt")
    private lateinit var entered: CountDownLatch
    private lateinit var release: CountDownLatch

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        val bytes = "Chapter one of a slowly opening book.\n".toByteArray()
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            GatedInputStream(ByteArrayInputStream(bytes), entered, release)
        }
    }

    @Test
    fun `pending external book is restored after activity recreation`() {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/plain")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val outState = Bundle()
        try {
            assertTrue("external book resolution never started", entered.await(10, TimeUnit.SECONDS))
            assertEquals(uri, controller.get().pendingExternalBookUri())
            controller.saveInstanceState(outState)
        } finally {
            controller.pause().stop().destroy()
        }

        // Recreate from the saved state as the system would after a rotation.
        // The gated stream keeps both resolutions pending until the assert below.
        val restored = Robolectric.buildActivity(MainActivity::class.java, intent).create(outState)
        try {
            assertEquals(
                "pending Open With request must survive recreation",
                uri,
                restored.get().pendingExternalBookUri()
            )
        } finally {
            release.countDown()
            restored.start().resume().pause().stop().destroy()
        }
    }

    private class GatedInputStream(
        private val delegate: InputStream,
        private val entered: CountDownLatch,
        private val release: CountDownLatch
    ) : InputStream() {
        private var gated = false

        private fun awaitGate() {
            if (gated) return
            gated = true
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
        }

        override fun read(): Int {
            awaitGate()
            return delegate.read()
        }

        override fun read(b: ByteArray): Int {
            awaitGate()
            return delegate.read(b)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            awaitGate()
            return delegate.read(b, off, len)
        }

        override fun available(): Int = delegate.available()

        override fun close() {
            delegate.close()
        }
    }
}
