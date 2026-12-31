package app.bookera.data.scan

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.data.local.BookEraDatabase
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExternalBookIntentOpenerTest {

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(listOf(database)) }

    private lateinit var context: Context
    private lateinit var database: BookEraDatabase
    private val contentUri = Uri.parse("content://bookera.test/opened.txt")
    private val bytes = "Chapter One\n\nA short book opened from another app.\n".toByteArray()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(contentUri) {
            ByteArrayInputStream(bytes)
        }
    }

    @Test
    fun `failed persistable grant still resolves the book and marks it non-durable without indexing`() =
        runBlocking {
            val result = ExternalBookIntentOpener.resolveAndIndex(
                appContext = context,
                request = IncomingBookIntent(uri = contentUri, mimeType = "text/plain"),
                bookDao = database.bookDao(),
                takePersistablePermission = { _, _ -> false }
            )

            val target = result.getOrThrow()
            assertFalse(target.durable)
            assertEquals(contentUri.toString(), target.uri)
            assertEquals("opened.txt", target.displayName)
            assertEquals("opened", target.title)
            assertEquals(BookFormat.TXT, target.format)
            assertTrue(target.fileSizeBytes >= 0L)
            assertTrue(target.fileHash.isNotBlank())
            assertTrue("transient open must not create a library row", database.bookDao().getAllBooks().isEmpty())
        }

    @Test
    fun `granted persistable permission indexes a durable library book`() = runBlocking {
        val result = ExternalBookIntentOpener.resolveAndIndex(
            appContext = context,
            request = IncomingBookIntent(uri = contentUri, mimeType = "text/plain"),
            bookDao = database.bookDao(),
            takePersistablePermission = { _, _ -> true }
        )

        val target = result.getOrThrow()
        assertTrue(target.durable)
        val rows = database.bookDao().getAllBooks()
        assertEquals(1, rows.size)
        assertEquals(target.fileHash, rows.single().fileHash)
        assertEquals(contentUri.toString(), rows.single().uri)
        assertEquals("opened", rows.single().title)
    }
}
