package ru.hse.logs.analyzers

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import ru.hse.logs.model.FieldValue
import ru.hse.logs.model.LogRecord
import ru.hse.logs.sources.FileSourceConfig
import ru.hse.logs.sources.InvalidPolicy
import ru.hse.logs.sources.SourceMode
import ru.hse.logs.sources.SourcesConfig

class AnalyzerSourcesTest {

    @Test
    fun `runner processes records from all sources`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val config = analyzers {
            analyzer("all_sources") {
                on("all") action {
                    print(R.string("message"))
                }
            }
        }

        val firstRecords = listOf(
            record("first record", "first")
        )

        val secondRecords = listOf(
            record("second record", "second")
        )

        val sources = SourcesConfig(
            sources = listOf(
                fileSource("first"),
                fileSource("second")
            )
        )

        val runner = AnalyzerRunner(
            analyzers = config,
            sourceFlowFactory = { source ->
                when (source.name) {
                    "first" -> firstRecords.asFlow()
                    "second" -> secondRecords.asFlow()
                    else -> error("Unknown source: ${source.name}")
                }
            },
            output = { outputLines.add(it) }
        )

        runner.run(sources)

        assertEquals(2, outputLines.size)
        assertEquals(
            setOf(
                "all_sources\tfirst record",
                "all_sources\tsecond record"
            ),
            outputLines.toSet()
        )
    }

    @Test
    fun `begin and end execute once for multiple sources`() = runBlocking {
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

        val sources = SourcesConfig(
            sources = listOf(
                fileSource("first"),
                fileSource("second")
            )
        )

        val runner = AnalyzerRunner(
            analyzers = config,
            sourceFlowFactory = { source ->
                listOf(
                    record("${source.name} record", source.name)
                ).asFlow()
            },
            output = { outputLines.add(it) }
        )

        runner.run(sources)

        assertEquals(4, outputLines.size)
        assertEquals("test\tBEGIN", outputLines.first())
        assertEquals("test\tEND", outputLines.last())
    }

    private fun fileSource(name: String): FileSourceConfig {
        return FileSourceConfig(
            name = name,
            path = "$name.ndjson",
            mode = SourceMode.ONCE,
            invalid = InvalidPolicy.FAIL
        )
    }

    private fun record(
        message: String,
        sourceName: String
    ): LogRecord {
        return LogRecord(
            sourceName = sourceName,
            recordNumber = 1,
            fields = mapOf(
                "message" to FieldValue.Text(message)
            )
        )
    }
}
