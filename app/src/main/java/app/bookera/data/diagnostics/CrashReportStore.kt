package app.bookera.data.diagnostics

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

/** What a crash report says about the app and the device. */
data class CrashEnvironment(
    val appVersionName: String,
    val appVersionCode: Int,
    val device: String,
    val androidRelease: String,
    val androidSdk: Int
)

/**
 * Keeps the last crash as a text file in app storage. It never leaves the device
 * unless the reader copies it.
 */
class CrashReportStore(
    private val environment: CrashEnvironment,
    private val reportFile: () -> File
) {

    private var previousHandler: Thread.UncaughtExceptionHandler? = null
    private var installedHandler: Thread.UncaughtExceptionHandler? = null

    /**
     * Saves the first uncaught exception, then lets [Thread]'s earlier handler end the app as usual.
     * Later ones are only side effects of the app going down, so they don't replace the report.
     */
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val crashed = AtomicBoolean()
        val handler = Thread.UncaughtExceptionHandler { thread, error ->
            try {
                if (crashed.compareAndSet(false, true)) save(error)
            } catch (_: Throwable) {
                // A failure here must not hide the crash itself.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
        previousHandler = previous
        installedHandler = handler
        Thread.setDefaultUncaughtExceptionHandler(handler)
    }

    /** Puts the earlier handler back, unless something else has replaced this one since. */
    fun uninstall() {
        val handler = installedHandler ?: return
        if (Thread.getDefaultUncaughtExceptionHandler() === handler) {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
        installedHandler = null
        previousHandler = null
    }

    fun save(error: Throwable, atMs: Long = System.currentTimeMillis()) {
        val file = reportFile()
        file.parentFile?.mkdirs()
        file.writeText(format(error, atMs), Charsets.UTF_8)
    }

    /** The last crash report, or null if there is none. Reads the disk. */
    fun read(): String? = try {
        reportFile().takeIf { it.isFile }?.readText(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
    } catch (_: IOException) {
        null
    }

    /**
     * Exception messages are left out on purpose: they can hold file names, paths,
     * or text from a book. Class names and code locations cannot.
     */
    internal fun format(error: Throwable, atMs: Long): String = buildString {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
        appendLine("BookEra crash report")
        appendLine("App: ${environment.appVersionName} (${environment.appVersionCode})")
        appendLine("Device: ${environment.device}")
        appendLine("Android: ${environment.androidRelease} (API ${environment.androidSdk})")
        appendLine("Time: ${time.format(Date(atMs))}")
        appendLine()

        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = error
        while (current != null && seen.size < MAX_CAUSES && seen.add(current)) {
            if (seen.size > 1) append("Caused by: ")
            appendLine(current.javaClass.name)
            val frames = current.stackTrace
            frames.take(MAX_FRAMES).forEach { appendLine("    at $it") }
            if (frames.size > MAX_FRAMES) appendLine("    ... ${frames.size - MAX_FRAMES} more")
            current = current.cause
        }
    }

    private companion object {
        const val MAX_CAUSES = 8
        const val MAX_FRAMES = 100
    }
}
