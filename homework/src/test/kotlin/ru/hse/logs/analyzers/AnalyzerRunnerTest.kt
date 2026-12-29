package ru.hse.logs.analyzers

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import ru.hse.logs.model.FieldValue
import ru.hse.logs.model.LogRecord
import ru.hse.logs.sources.sources
import ru.hse.logs.sources.ONCE
import ru.hse.logs.sources.FAIL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertTrue

class AnalyzerRunnerTest {

    @Test
    fun `begin and end execute in correct order`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val config = analyzers {
            analyzer("test") {
                BEGIN {
                    print("BEGIN")
                }

                on("all") action {
                    print(R.string("message"))
                }

                END {
                    print("END")
                }
            }
        }

        val runner = AnalyzerRunner(config) {
            outputLines.add(it)
        }

        runner.run(
            listOf(
                record("first"),
                record("second")
            ).asFlow()
        )

        assertEquals(
            listOf(
                "test\tBEGIN",
                "test\tfirst",
                "test\tsecond",
                "test\tEND"
            ),
            outputLines
        )
    }

    @Test
    fun `end does not execute after failure`() = runBlocking {
        var endExecuted = false

        val config = analyzers {
            analyzer("test") {
                END {
                    endExecuted = true
                }

                on("all") action {
                    error("Processing failed")
                }
            }
        }

        val runner = AnalyzerRunner(config)

        val exception = assertFailsWith<AnalyzerExecutionException> {
            runner.run(
                listOf(record("first")).asFlow()
            )
        }

        assertEquals("Processing failed", exception.cause?.message)
        assertEquals(false, endExecuted)
    }

    @Test
    fun `all analyzers process the same records`() = runBlocking {
        val processedByFirst = mutableListOf<String>()
        val processedBySecond = mutableListOf<String>()

        val config = analyzers {
            analyzer("first") {
                on("all") action {
                    processedByFirst += R.string("message")
                }
            }

            analyzer("second") {
                on("all") action {
                    processedBySecond += R.string("message")
                }
            }
        }

        AnalyzerRunner(config).run(
            listOf(
                record("one"),
                record("two")
            ).asFlow()
        )

        assertEquals(
            listOf("one", "two"),
            processedByFirst
        )

        assertEquals(
            listOf("one", "two"),
            processedBySecond
        )
    }

    @Test
    fun `repeated runs reset analyzer state and execute lifecycle`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val config = analyzers {
            analyzer("test") {
                val total = variable("total", 0L)

                BEGIN {
                    print("BEGIN")
                }

                on("all") action {
                    total.value++
                }

                END {
                    print(total.value)
                }
            }
        }

        val runner = AnalyzerRunner(config) {
            outputLines.add(it)
        }

        runner.run(
            listOf(
                record("first"),
                record("second")
            ).asFlow()
        )

        runner.run(
            listOf(
                record("third")
            ).asFlow()
        )

        assertEquals(
            listOf(
                "test\tBEGIN",
                "test\t2",
                "test\tBEGIN",
                "test\t1"
            ),
            outputLines
        )
    }


    @Test
    fun `source flow factory is called only once for multiple analyzers`() = runBlocking {
        var sourceFactoryCalls = 0

        val processedByFirst = mutableListOf<String>()
        val processedBySecond = mutableListOf<String>()

        val sourceConfig = sources {
            file("test") {
                path = "unused.jsonl"
                mode = ONCE
                invalid = FAIL
            }
        }

        val config = analyzers {
            analyzer("first") {
                on("all") action {
                    processedByFirst.add(R.string("message"))
                }
            }

            analyzer("second") {
                on("all") action {
                    processedBySecond.add(R.string("message"))
                }
            }
        }

        val runner = AnalyzerRunner(
            analyzers = config,
            sourceFlowFactory = {
                sourceFactoryCalls++
                listOf(
                    record("first"),
                    record("second")
                ).asFlow()
            }
        )

        runner.run(sourceConfig)

        assertEquals(1, sourceFactoryCalls)
        assertEquals(listOf("first", "second"), processedByFirst)
        assertEquals(listOf("first", "second"), processedBySecond)
    }


    @Test
    fun `source is backpressured when analyzer is slower`() = runBlocking {
        val produced = AtomicInteger(0)
        val processed = AtomicInteger(0)
        val maxOutstanding = AtomicInteger(0)

        val config = analyzers {
            analyzer("slow") {
                on("all") action {
                    Thread.sleep(2)

                    processed.incrementAndGet()
                }
            }
        }

        val records = flow {
            repeat(1000) { index ->
                val currentProduced = produced.incrementAndGet()
                val outstanding = currentProduced - processed.get()

                maxOutstanding.updateAndGet { currentMax ->
                    maxOf(currentMax, outstanding)
                }

                emit(record("record-$index"))
            }
        }.flowOn(Dispatchers.Default)

        AnalyzerRunner(config).run(records)

        assertEquals(1000, produced.get())
        assertEquals(1000, processed.get())

        assertEquals(
            true,
            maxOutstanding.get() < 1000,
            "Источник успел произвести все записи без ограничения"
        )
    }

    @Test
    fun `source is cancelled when analyzer fails`() = runBlocking {
        var sourceCancelled = false

        val config = analyzers {
            analyzer("failing") {
                on("all") action {
                    error("Processing failed")
                }
            }
        }

        val records = flow {
            try {
                emit(record("first"))
                awaitCancellation()
            } finally {
                sourceCancelled = true
            }
        }

        val runner = AnalyzerRunner(config)

        val exception = assertFailsWith<AnalyzerExecutionException> {
            runner.run(records)
        }

        assertEquals("Processing failed", exception.cause?.message)
        assertEquals(true, sourceCancelled)
    }

    @Test
    fun `analyzers process records concurrently`() = runBlocking {
        val bothStarted = CountDownLatch(2)

        val config = analyzers {
            analyzer("first") {
                on("all") action {
                    bothStarted.countDown()

                    assertTrue(
                        bothStarted.await(2, TimeUnit.SECONDS),
                        "Первый анализатор не дождался второго"
                    )
                }
            }

            analyzer("second") {
                on("all") action {
                    bothStarted.countDown()

                    assertTrue(
                        bothStarted.await(2, TimeUnit.SECONDS),
                        "Второй анализатор не дождался первого"
                    )
                }
            }
        }

        withContext(Dispatchers.Default) {
            AnalyzerRunner(config).run(
                listOf(record("test")).asFlow()
            )
        }
    }

    @Test
    fun `rule failure contains analyzer and record details`() = runBlocking {
        val config = analyzers {
            analyzer("errors") {
                on("error") action {
                    error("Processing failed")
                }
            }
        }

        val runner = AnalyzerRunner(config)

        val record = LogRecord(
            sourceName = "input",
            recordNumber = 15,
            lineNumber = 18,
            fields = mapOf(
                "message" to FieldValue.Text("Failure")
            )
        )

        val exception = assertFailsWith<AnalyzerExecutionException> {
            runner.run(listOf(record).asFlow())
        }

        assertEquals("errors", exception.analyzerName)
        assertEquals("action", exception.phase)
        assertEquals("error", exception.ruleName)
        assertEquals("input", exception.sourceName)
        assertEquals(15L, exception.recordNumber)
        assertEquals(18L, exception.lineNumber)
        assertEquals("Processing failed", exception.cause?.message)
    }

    @Test
    fun `condition failure contains analyzer and record details`() = runBlocking {
        val config = analyzers {
            analyzer("errors") {
                on("error") {
                    error("Condition failed")
                } action {
                    print("This should not execute")
                }
            }
        }

        val runner = AnalyzerRunner(config)

        val record = LogRecord(
            sourceName = "input",
            recordNumber = 20,
            lineNumber = 25,
            fields = mapOf(
                "message" to FieldValue.Text("Failure")
            )
        )

        val exception = assertFailsWith<AnalyzerExecutionException> {
            runner.run(listOf(record).asFlow())
        }

        assertEquals("errors", exception.analyzerName)
        assertEquals("condition", exception.phase)
        assertEquals("error", exception.ruleName)
        assertEquals("input", exception.sourceName)
        assertEquals(20L, exception.recordNumber)
        assertEquals(25L, exception.lineNumber)
        assertEquals("Condition failed", exception.cause?.message)
    }

    @Test
    fun `begin failure contains analyzer details`() = runBlocking {
        val config = analyzers {
            analyzer("startup") {
                BEGIN {
                    error("Startup failed")
                }
            }
        }

        val runner = AnalyzerRunner(config)

        val exception = assertFailsWith<AnalyzerExecutionException> {
            runner.run(emptyList<LogRecord>().asFlow())
        }

        assertEquals("startup", exception.analyzerName)
        assertEquals("BEGIN", exception.phase)
        assertEquals("Startup failed", exception.cause?.message)
    }

    @Test
    fun `end failure contains analyzer details`() = runBlocking {
        val config = analyzers {
            analyzer("shutdown") {
                END {
                    error("Shutdown failed")
                }
            }
        }

        val runner = AnalyzerRunner(config)

        val exception = assertFailsWith<AnalyzerExecutionException> {
            runner.run(emptyList<LogRecord>().asFlow())
        }

        assertEquals("shutdown", exception.analyzerName)
        assertEquals("END", exception.phase)
        assertEquals("Shutdown failed", exception.cause?.message)
    }

    private fun record(message: String): LogRecord {
        return LogRecord(
            sourceName = "test",
            recordNumber = 1,
            fields = mapOf(
                "message" to FieldValue.Text(message)
            )
        )
    }
}
