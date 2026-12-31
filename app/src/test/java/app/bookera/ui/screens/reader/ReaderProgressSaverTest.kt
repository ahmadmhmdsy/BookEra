package app.bookera.ui.screens.reader

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.TocEntry
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.local.dao.ReadingProgressDao
import app.bookera.data.local.entity.ReadingProgressEntity
import app.bookera.data.repository.LibraryRepository
import app.bookera.domain.model.LibraryBook
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderProgressSaverTest {

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(listOf(database)) }

    private lateinit var database: BookEraDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun `turning back while a newer page is still being written saves the page turned back to`() = runTest {
        val writes = CompletableDeferred<Unit>()
        val progressDao = database.readingProgressDao()
        val repository = LibraryRepository(
            bookDao = database.bookDao(),
            readingProgressDao = object : ReadingProgressDao by progressDao {
                override suspend fun upsert(progress: ReadingProgressEntity) {
                    writes.await()
                    progressDao.upsert(progress)
                }
            },
            collectionDao = database.collectionDao(),
            watchedFolderDao = database.watchedFolderDao(),
            pageViewDao = database.pageViewDao()
        )
        val readerScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val session = ReaderSession(HASH, readerScope).apply {
            openedDocument = FourPages
            activeBook = LibraryBook(
                uri = "file:///four.pdf",
                fileHash = HASH,
                displayName = "four.pdf",
                title = "four",
                format = BookFormat.PDF
            )
        }
        val saver = ReaderProgressSaver(session, repository, debounceSaveDelayMs = 1_000L)

        session.show(page = 1)
        saver.onPause()

        session.show(page = 3)
        saver.scheduleProgressSave()
        advanceUntilIdle()

        session.show(page = 1)
        saver.scheduleProgressSave()
        advanceUntilIdle()
        saver.onPause()

        writes.complete(Unit)
        repository.awaitPendingProgressSaves()
        assertEquals(1, repository.getReadingProgress(HASH)?.locator?.page)
        assertEquals(1, progressDao.getByFileHash(HASH)?.locatorJson?.page)
        readerScope.cancel()
    }

    private fun ReaderSession.show(page: Int) = uiState.update {
        it.copy(
            contentState = ReaderContentState.Ready(
                layoutKind = LayoutKind.PAGED,
                currentUnitIndex = page,
                totalUnits = FourPages.units,
                toc = emptyList(),
                unitTitle = null,
                currentPageInUnit = 0,
                totalPagesInUnit = 1,
                currentCharOffset = 0,
                totalProgression = 0.0,
                isRtlContent = false,
                isRtlPageTurn = false,
                paginatedUnit = null,
                pageBitmap = null,
                isLoadingUnit = false
            )
        )
    }

    private object FourPages : OpenedDocument {
        override val layoutKind = LayoutKind.PAGED
        override val toc = emptyList<TocEntry>()
        override val units = 4
        override suspend fun unitText(index: Int) = ""
        override suspend fun search(query: String) = emptyList<Locator>()
        override fun resolve(locator: Locator) = locator
        override fun close() = Unit
    }

    private companion object {
        const val HASH = "hash_four"
    }
}
