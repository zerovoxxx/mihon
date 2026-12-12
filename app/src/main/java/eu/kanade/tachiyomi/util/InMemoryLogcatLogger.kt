package eu.kanade.tachiyomi.util

import logcat.LogPriority
import logcat.LogcatLogger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A [LogcatLogger] that keeps the most recent log entries of the current process in a bounded
 * in-memory ring buffer, so they can be exported without reading the system log through a
 * `logcat` process.
 *
 * The buffer is bounded both by the number of entries and by the total number of characters,
 * dropping the oldest entries first.
 */
class InMemoryLogcatLogger(
    private val minPriorityProvider: () -> LogPriority,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxTotalChars: Int = DEFAULT_MAX_TOTAL_CHARS,
    private val clock: () -> Long = System::currentTimeMillis,
    zoneId: ZoneId = ZoneId.systemDefault(),
) : LogcatLogger {

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxTotalChars > 0) { "maxTotalChars must be positive" }
    }

    private val timestampFormatter = DateTimeFormatter.ofPattern(TIMESTAMP_PATTERN).withZone(zoneId)

    private val lock = Any()
    private val entries = ArrayDeque<String>()
    private var totalChars = 0

    override fun isLoggable(priority: LogPriority): Boolean {
        return priority >= minPriorityProvider()
    }

    override fun isLoggable(priority: LogPriority, tag: String): Boolean {
        return isLoggable(priority)
    }

    override fun log(priority: LogPriority, tag: String, message: String) {
        val entry = format(priority, tag, message)
        synchronized(lock) {
            entries.addLast(entry)
            totalChars += entry.length
            while (entries.size > maxEntries || (totalChars > maxTotalChars && entries.size > 1)) {
                totalChars -= entries.removeFirst().length
            }
        }
    }

    /**
     * Returns a copy of the buffered entries, oldest first.
     */
    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }

    /**
     * Returns the buffered entries, oldest first, as a single text block.
     */
    fun snapshotText(): String = snapshot().joinToString(separator = "\n")

    fun clear() {
        synchronized(lock) {
            entries.clear()
            totalChars = 0
        }
    }

    private fun format(priority: LogPriority, tag: String, message: String): String {
        val timestamp = timestampFormatter.format(Instant.ofEpochMilli(clock()))
        val threadName = Thread.currentThread().name
        val header = "$timestamp ${priority.shortLabel}/$tag($threadName): "
        val truncated = if (message.length > MAX_MESSAGE_CHARS) {
            message.take(MAX_MESSAGE_CHARS) + "… [truncated ${message.length - MAX_MESSAGE_CHARS} chars]"
        } else {
            message
        }
        // Prefix every line like logcat does so multi-line messages (e.g. stack traces) stay greppable
        return truncated.lineSequence().joinToString(separator = "\n") { header + it }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 2000
        const val DEFAULT_MAX_TOTAL_CHARS = 1_000_000
        const val MAX_MESSAGE_CHARS = 16_000

        private const val TIMESTAMP_PATTERN = "yyyy-MM-dd HH:mm:ss.SSS Z"

        /**
         * Returns the [InMemoryLogcatLogger] installed in [LogcatLogger.loggers], if any.
         */
        fun installed(): InMemoryLogcatLogger? {
            if (!LogcatLogger.isInstalled) return null
            return LogcatLogger.loggers.firstNotNullOfOrNull { it as? InMemoryLogcatLogger }
        }
    }
}

private val LogPriority.shortLabel: String
    get() = when (this) {
        LogPriority.VERBOSE -> "V"
        LogPriority.DEBUG -> "D"
        LogPriority.INFO -> "I"
        LogPriority.WARN -> "W"
        LogPriority.ERROR -> "E"
        LogPriority.ASSERT -> "A"
    }
