package app.bookera.data.diagnostics

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LogEntry(
    val timestampMs: Long,
    val level: String,
    val tag: String,
    val message: String
) {
    fun formatLine(): String {
        val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        val timeStr = formatter.format(Date(timestampMs))
        return "$timeStr [$level/$tag] $message"
    }
}

class RingBufferLogger(private val capacity: Int = 200) {
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(capacity)
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun log(level: String, tag: String, message: String) {
        val entry = LogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        synchronized(lock) {
            if (buffer.size >= capacity) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList()
        }
    }

    fun i(tag: String, message: String) = log("I", tag, message)
    fun w(tag: String, message: String) = log("W", tag, message)
    fun e(tag: String, message: String) = log("E", tag, message)

    fun lastLines(limit: Int = 200): List<String> =
        entries.value.takeLast(limit).map { it.formatLine() }
}

data class ScanStats(
    val lastScanAtMs: Long? = null,
    val lastScanDurationMs: Long? = null
)

class ScanStatsTracker {
    private val _stats = MutableStateFlow(ScanStats())
    val stats: StateFlow<ScanStats> = _stats.asStateFlow()

    fun recordScan(completedAtMs: Long = System.currentTimeMillis(), durationMs: Long) {
        _stats.value = ScanStats(
            lastScanAtMs = completedAtMs,
            lastScanDurationMs = durationMs
        )
    }
}
