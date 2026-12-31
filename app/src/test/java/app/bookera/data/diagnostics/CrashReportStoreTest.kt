package app.bookera.data.diagnostics

import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashReportStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val environment = CrashEnvironment("0.5", 7, "Maker Model", "16", 36)
    private var originalHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun rememberHandler() {
        originalHandler = Thread.getDefaultUncaughtExceptionHandler()
    }

    @After
    fun restoreHandler() {
        Thread.setDefaultUncaughtExceptionHandler(originalHandler)
    }

    private fun store(file: File = File(tempFolder.root, "crash/last.txt")) =
        CrashReportStore(environment) { file }

    @Test
    fun `report names the app, device, Android version, exception and code location`() {
        val report = store().format(IllegalStateException("x"), atMs = 0L)

        assertTrue(report.contains("App: 0.5 (7)"))
        assertTrue(report.contains("Device: Maker Model"))
        assertTrue(report.contains("Android: 16 (API 36)"))
        assertTrue(report.contains("Time: 1970-01-01 00:00:00 UTC"))
        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("at ${javaClass.name}"))
    }

    @Test
    fun `report leaves out file names and book text from every message`() {
        val cause = IOException("/storage/emulated/0/Books/My Secret Diary.epub: open failed")
        val error = IllegalStateException("Bad chapter: كان يا ما كان", cause).apply {
            addSuppressed(IOException("content://media/external/file/35"))
        }

        val report = store().format(error, atMs = 0L)

        assertTrue(report.contains("Caused by: java.io.IOException"))
        listOf("Secret", "epub", "/storage", "كان", "Bad chapter", "content://").forEach {
            assertFalse("The report contains \"$it\"", report.contains(it))
        }
    }

    @Test
    fun `very deep stacks and causes that point at each other stay small`() {
        val first = IllegalStateException()
        val second = IllegalArgumentException(first)
        first.initCause(second)
        first.stackTrace = Array(1_000) { StackTraceElement("a.B", "loop", "B.kt", it) }

        val report = store().format(first, atMs = 0L)

        assertTrue(report.contains("... 900 more"))
        assertEquals(1, Regex("Caused by:").findAll(report).count())
    }

    @Test
    fun `an uncaught exception is saved and still reaches the earlier handler`() {
        var forwarded: Throwable? = null
        Thread.setDefaultUncaughtExceptionHandler { _, error -> forwarded = error }
        val store = store()
        assertNull(store.read())
        store.install()

        val crash = IllegalStateException("private")
        Thread { throw crash }.apply { start(); join() }

        assertSame(crash, forwarded)
        assertTrue(store.read()!!.contains("java.lang.IllegalStateException"))
    }

    @Test
    fun `a second crash while the app goes down keeps the first report`() {
        val forwarded = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> forwarded += error }
        val store = store()
        store.install()

        val first = IllegalStateException()
        val second = UnsupportedOperationException()
        listOf(first, second).forEach { crash -> Thread { throw crash }.apply { start(); join() } }

        assertEquals(listOf(first, second), forwarded)
        assertTrue(store.read()!!.contains("java.lang.IllegalStateException"))
        assertFalse(store.read()!!.contains("UnsupportedOperationException"))
    }

    @Test
    fun `uninstall puts the earlier handler back`() {
        val earlier = Thread.UncaughtExceptionHandler { _, _ -> }
        Thread.setDefaultUncaughtExceptionHandler(earlier)
        val store = store()
        store.install()

        store.uninstall()

        assertSame(earlier, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun `a report that cannot be written does not hide the crash`() {
        var forwarded: Throwable? = null
        Thread.setDefaultUncaughtExceptionHandler { _, error -> forwarded = error }
        CrashReportStore(environment) { throw IOException("no storage") }.install()

        val crash = IllegalStateException()
        Thread { throw crash }.apply { start(); join() }

        assertSame(crash, forwarded)
    }
}
