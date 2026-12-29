package ru.hse.logs.analyzers

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import ru.hse.logs.model.FieldValue
import ru.hse.logs.model.LogRecord

class AnalyzerLifecycleTest {

    @Test
    fun `end is not executed when source fails`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val config = analyzers {
            analyzer("test") {
                BEGIN {
                    print("BEGIN")
                }

                END {
                    print("END")
                }
            }
        }

        val runner = AnalyzerRunner(config) {
            outputLines.add(it)
        }

        val failingRecords = flow {
            emit(record())
            error("Source failed")
        }

        assertFailsWith<IllegalStateException> {
            runner.run(failingRecords)
        }

        assertEquals(
            listOf("test\tBEGIN"),
            outputLines
        )
    }

    @Test
    fun `begin and end execute for empty flow`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val config = analyzers {
            analyzer("test") {
                BEGIN {
                    print("BEGIN")
                }

                END {
                    print("END")
                }
            }
        }

        val runner = AnalyzerRunner(config) {
            outputLines.add(it)
        }

        runner.run(emptyList<LogRecord>().asFlow())

        assertEquals(
            listOf("test\tBEGIN", "test\tEND"),
            outputLines
        )
    }

    @Test
    fun `end is not executed when analyzer fails`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val analyzer = AnalyzerModel(
            name = "test",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {
                        error("Analyzer failed")
                    }
                )
            ),
            beginAction = {
                print("BEGIN")
            },
            endAction = {
                print("END")
            }
        )

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            output = outputLines::add
        )

        val exception = assertFailsWith<AnalyzerExecutionException> {
            runner.run(flow {
                emit(record())
            })
        }

        assertEquals("Analyzer failed", exception.cause?.message)

        assertEquals(
            listOf("test\tBEGIN"),
            outputLines
        )
    }

    private fun record(): LogRecord {
        return LogRecord(
            sourceName = "test",
            recordNumber = 1,
            fields = mapOf(
                "message" to FieldValue.Text("test")
            )
        )
    }
}
