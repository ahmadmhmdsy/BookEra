package app.bookera.testsupport

import android.annotation.SuppressLint
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.LibraryRepository
import app.bookera.di.AppContainer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.withTimeoutOrNull
import org.robolectric.Shadows

private const val DEADLINE_SECONDS = 20L

/** Runs main-thread work until [isDone]; fails, naming [what], when it never is. */
fun awaitBackgroundWork(what: String, runMainThreadWork: () -> Unit, isDone: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)
    while (true) {
        runMainThreadWork()
        if (isDone()) return
        check(System.nanoTime() < deadline) { "$what still running after $DEADLINE_SECONDS s" }
        Thread.sleep(1)
    }
}

/** Blocks until [wait] returns; fails, naming [what], when it takes too long. */
fun awaitOffMainThread(what: String, wait: suspend () -> Unit) = runBlocking {
    withTimeoutOrNull(TimeUnit.SECONDS.toMillis(DEADLINE_SECONDS)) { wait() }
        ?: error("$what still running after $DEADLINE_SECONDS s")
}

fun idleMainLooper() = Shadows.shadowOf(Looper.getMainLooper()).idle()

/**
 * Clears the store and waits for its ViewModels' coroutines to end. `clear()` only cancels them:
 * one that is inside a query or a file read goes on, then resumes on the main dispatcher.
 */
@SuppressLint("RestrictedApi")
fun ViewModelStore.clearAndAwait(runMainThreadWork: () -> Unit) {
    val jobs = keys().mapNotNull { get(it)?.viewModelScope?.coroutineContext?.job }
    clear()
    awaitBackgroundWork("ViewModel coroutines", runMainThreadWork) { jobs.all { it.isCompleted } }
}

/** Closes the container's database once its saves, scans and queries have ended. */
fun CloseAppDataRule.closeWhenIdle(container: AppContainer) {
    try {
        idleMainLooper()
        awaitOffMainThread("Progress saves") { container.libraryRepository.awaitPendingProgressSaves() }
        awaitOffMainThread("Library scan") { container.scanCoordinator.awaitBackgroundWork() }
        awaitRoomIdle(::idleMainLooper)
    } finally {
        container.database.close()
    }
}

/** Closes databases the test built itself once their queries have ended. */
fun CloseAppDataRule.closeWhenIdle(databases: List<BookEraDatabase>) {
    try {
        awaitRoomIdle(::idleMainLooper)
    } finally {
        databases.forEach { it.close() }
    }
}

/** Ends every ViewModel, then closes every container, even when one of them fails. */
fun CloseAppDataRule.closeWhenIdle(viewModelStores: List<ViewModelStore>, containers: List<AppContainer>) {
    val failures = viewModelStores.map { runCatching { it.clearAndAwait(::idleMainLooper) } } +
        containers.map { runCatching { closeWhenIdle(it) } }
    failures.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
}

/** Puts a ViewModel the test built itself into [store], so that [clearAndAwait] reaches it. */
@SuppressLint("RestrictedApi")
fun <T : ViewModel> T.ownedBy(store: ViewModelStore): T = also { store.put("test_${store.keys().size}", it) }

/** Ends the ViewModels, saves and queries of a test that replaced the main dispatcher. */
@OptIn(ExperimentalCoroutinesApi::class)
fun CloseAppDataRule.closeWhenIdle(
    viewModelStore: ViewModelStore,
    testDispatcher: TestDispatcher,
    libraryRepository: LibraryRepository,
    database: BookEraDatabase
) {
    val runMainThreadWork = {
        testDispatcher.scheduler.advanceUntilIdle()
        idleMainLooper()
    }
    try {
        viewModelStore.clearAndAwait(runMainThreadWork)
        awaitOffMainThread("Progress saves") { libraryRepository.awaitPendingProgressSaves() }
        awaitRoomIdle(runMainThreadWork)
    } finally {
        database.close()
        Dispatchers.resetMain()
    }
}
