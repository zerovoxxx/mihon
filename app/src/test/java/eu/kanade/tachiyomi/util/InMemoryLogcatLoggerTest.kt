package eu.kanade.tachiyomi.util

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldStartWith
import logcat.LogPriority
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InMemoryLogcatLoggerTest {

    // 2026-12-12 01:21:45.123 UTC
    private val fixedTime = 1_797_038_505_123L

    private fun logger(
        minPriority: LogPriority = LogPriority.VERBOSE,
        maxEntries: Int = InMemoryLogcatLogger.DEFAULT_MAX_ENTRIES,
        maxTotalChars: Int = InMemoryLogcatLogger.DEFAULT_MAX_TOTAL_CHARS,
    ) = InMemoryLogcatLogger(
        minPriorityProvider = { minPriority },
        maxEntries = maxEntries,
        maxTotalChars = maxTotalChars,
        clock = { fixedTime },
        zoneId = ZoneOffset.ofHours(8),
    )

    @Test
    fun `keeps only the most recent entries up to the capacity`() {
        val logger = logger(maxEntries = 3)

        repeat(5) { logger.log(LogPriority.INFO, "Tag", "message $it") }

        val snapshot = logger.snapshot()
        snapshot shouldHaveSize 3
        snapshot.map { it.substringAfter(": ") } shouldContainExactly listOf("message 2", "message 3", "message 4")
    }

    @Test
    fun `drops oldest entries when the total size budget is exceeded`() {
        val logger = logger(maxTotalChars = 200)

        repeat(10) { logger.log(LogPriority.INFO, "Tag", "x".repeat(50) + it) }

        val snapshot = logger.snapshot()
        (snapshot.sumOf { it.length } <= 200) shouldBe true
        (snapshot.size < 10) shouldBe true
        snapshot.last() shouldEndWith "9"
    }

    @Test
    fun `filters by the provided minimum priority`() {
        var minPriority = LogPriority.WARN
        val logger = InMemoryLogcatLogger(minPriorityProvider = { minPriority })

        logger.isLoggable(LogPriority.DEBUG) shouldBe false
        logger.isLoggable(LogPriority.INFO, "Tag") shouldBe false
        logger.isLoggable(LogPriority.WARN) shouldBe true
        logger.isLoggable(LogPriority.ERROR, "Tag") shouldBe true

        minPriority = LogPriority.VERBOSE
        logger.isLoggable(LogPriority.VERBOSE) shouldBe true
    }

    @Test
    fun `formats entries with timestamp, level, tag and message`() {
        val logger = logger()

        logger.log(LogPriority.ERROR, "NetworkHelper", "Authorization: ██")

        val entry = logger.snapshot().single()
        entry shouldStartWith "2026-12-12 09:21:45.123 +0800 E/NetworkHelper("
        entry shouldEndWith "): Authorization: ██"
    }

    @Test
    fun `prefixes every line of multi-line messages`() {
        val logger = logger()

        logger.log(LogPriority.ERROR, "Crash", "java.lang.RuntimeException: boom\n\tat Foo.bar(Foo.kt:1)")

        val lines = logger.snapshotText().lines()
        lines shouldHaveSize 2
        lines.forEach { it shouldStartWith "2026-12-12 09:21:45.123 +0800 E/Crash(" }
        lines[1] shouldEndWith ": \tat Foo.bar(Foo.kt:1)"
    }

    @Test
    fun `truncates very long messages`() {
        val logger = logger()

        logger.log(LogPriority.INFO, "Tag", "a".repeat(InMemoryLogcatLogger.MAX_MESSAGE_CHARS + 10))

        logger.snapshot().single() shouldEndWith "[truncated 10 chars]"
    }

    @Test
    fun `clear empties the buffer`() {
        val logger = logger()
        logger.log(LogPriority.INFO, "Tag", "message")

        logger.clear()

        logger.snapshot().shouldBeEmpty()
        logger.snapshotText() shouldBe ""
    }

    @Test
    fun `concurrent writes are safe and bounded`() {
        val maxEntries = 500
        val logger = logger(maxEntries = maxEntries)
        val threads = 8
        val perThread = 1_000
        val executor = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)

        repeat(threads) { t ->
            executor.execute {
                start.await()
                repeat(perThread) { i -> logger.log(LogPriority.INFO, "T$t", "message $i") }
                done.countDown()
            }
        }
        start.countDown()
        done.await(30, TimeUnit.SECONDS) shouldBe true
        executor.shutdown()

        val snapshot = logger.snapshot()
        snapshot shouldHaveSize maxEntries
        snapshot.forEach { it shouldStartWith "2026-12-12 09:21:45.123 +0800 I/T" }
    }

    @Test
    fun `rejects invalid capacities`() {
        assertThrows<IllegalArgumentException> { logger(maxEntries = 0) }
        assertThrows<IllegalArgumentException> { logger(maxTotalChars = 0) }
    }
}
