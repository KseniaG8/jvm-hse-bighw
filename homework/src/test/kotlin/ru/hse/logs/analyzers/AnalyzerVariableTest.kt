package ru.hse.logs.analyzers

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import ru.hse.logs.model.FieldValue
import ru.hse.logs.model.LogRecord

class AnalyzerVariableTest {

    @Test
    fun `variable preserves value between records`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val config = analyzers {
            analyzer("counter") {
                val total = variable("total", 0L)

                on("all") action {
                    total.value += 1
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
            listOf(record(), record(), record()).asFlow()
        )

        assertEquals(
            listOf("counter\t3"),
            outputLines
        )
    }

    @Test
    fun `variable resets between runs`() = runBlocking {
        val outputLines = mutableListOf<String>()

        val config = analyzers {
            analyzer("counter") {
                val total = variable("total", 0L)

                on("all") action {
                    total.value += 1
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
            listOf(record(), record()).asFlow()
        )

        runner.run(
            listOf(record()).asFlow()
        )

        assertEquals(
            listOf("counter\t2", "counter\t1"),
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