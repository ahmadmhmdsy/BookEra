package app.bookera.testsupport

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.rules.ExternalResource

/**
 * Runs [close] after the Compose rule has disposed the screen, and lets it wait for Room.
 *
 * `@After` methods run while the screen is still alive, and cancelling a coroutine does not stop a
 * query that has already started. Closing the database at that point makes the query fail in the
 * background, which fails this test or a later one.
 *
 * Use with `@get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)`.
 */
@SuppressLint("RestrictedApi")
class CloseAppDataRule(private val close: CloseAppDataRule.() -> Unit) : ExternalResource() {

    private val roomThreads = Executors.newFixedThreadPool(4)
    private val pendingRoomTasks = AtomicInteger()

    override fun before() {
        // Room databases built without their own executor run every query through this one.
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) {
                pendingRoomTasks.incrementAndGet()
                roomThreads.execute {
                    try {
                        runnable.run()
                    } finally {
                        pendingRoomTasks.decrementAndGet()
                    }
                }
            }

            override fun postToMainThread(runnable: Runnable) {
                Handler(Looper.getMainLooper()).post(runnable)
            }

            override fun isMainThread(): Boolean = Looper.getMainLooper().thread === Thread.currentThread()
        })
    }

    override fun after() {
        try {
            close()
        } finally {
            ArchTaskExecutor.getInstance().setDelegate(null)
            roomThreads.shutdown()
        }
    }

    /** Waits until no query is queued or running. Stop whatever starts new queries first. */
    fun awaitRoomIdle(runMainThreadWork: () -> Unit) {
        awaitBackgroundWork("Room queries", runMainThreadWork) { pendingRoomTasks.get() == 0 }
    }
}
