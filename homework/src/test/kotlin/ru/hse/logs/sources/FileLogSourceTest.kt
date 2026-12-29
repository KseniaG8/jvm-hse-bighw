package ru.hse.logs.sources

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempFile
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class FileLogSourceTest {

    @Test
    fun `reads all records in once mode`() = runBlocking {
        val file = createTempFile("logs", ".jsonl")
        file.writeText(
            """
                {"level":"INFO","message":"First"}
                {"level":"ERROR","message":"Second"}
                """.trimIndent()
        )

        val config = FileSourceConfig(
            name = "test-file",
            path = file.toString(),
            mode = SourceMode.ONCE,
            invalid = InvalidPolicy.FAIL
        )

        val records = FileLogSource(config).records().toList()

        assertEquals(2, records.size)
        assertEquals("test-file", records[0].sourceName)
        assertEquals(1L, records[0].recordNumber)
        assertEquals(2L, records[1].recordNumber)
        assertEquals(1L, records[0].lineNumber)
        assertEquals(2L, records[1].lineNumber)
    }

    @Test
    fun `reads last line without trailing newline`() = runBlocking {
        val file = createTempFile("logs", ".jsonl")
        file.writeText(
            """{"level":"ERROR","message":"Last record"}"""
        )

        val config = FileSourceConfig(
            name = "test-file",
            path = file.toString(),
            mode = SourceMode.ONCE,
            invalid = InvalidPolicy.FAIL
        )

        val records = FileLogSource(config).records().toList()

        assertEquals(1, records.size)
        assertEquals(1L, records[0].recordNumber)
        assertEquals(1L, records[0].lineNumber)
    }

    @Test
    fun `accepts empty file`() = runBlocking {
        val file = createTempFile("logs", ".jsonl")
        file.writeText("")

        val config = FileSourceConfig(
            name = "test-file",
            path = file.toString(),
            mode = SourceMode.ONCE,
            invalid = InvalidPolicy.FAIL
        )

        val records = FileLogSource(config).records().toList()

        assertEquals(0, records.size)
    }

    @Test
    fun `fails on invalid line with fail policy`() = runBlocking {
        val file = createTempFile("logs", ".jsonl")
        file.writeText(
            """
                {"level":"INFO"}
                invalid json
                """.trimIndent()
        )

        val config = FileSourceConfig(
            name = "test-file",
            path = file.toString(),
            mode = SourceMode.ONCE,
            invalid = InvalidPolicy.FAIL
        )

        val exception = assertFailsWith<IllegalArgumentException> {
            FileLogSource(config).records().toList()
        }

        kotlin.test.assertTrue(exception.message!!.contains("строка 2"))
    }

    @Test
    fun `skips invalid lines with skip policy`() = runBlocking {
        val file = createTempFile("logs", ".jsonl")
        file.writeText(
            """
                {"level":"INFO"}
                invalid json
                {"level":"ERROR"}
                """.trimIndent()
        )

        val config = FileSourceConfig(
            name = "test-file",
            path = file.toString(),
            mode = SourceMode.ONCE,
            invalid = InvalidPolicy.SKIP
        )

        val records = FileLogSource(config).records().toList()

        assertEquals(2, records.size)
        assertEquals(1L, records[0].recordNumber)
        assertEquals(2L, records[1].recordNumber)
        assertEquals(3L, records[1].lineNumber)
    }

    @Test
    fun `follow mode reads new records only after newline`() = runBlocking {
        val file = createTempFile("logs", ".jsonl")
        file.writeText("""{"level":"INFO","message":"First"}""" + "\n")

        val config = FileSourceConfig(
            name = "test-file",
            path = file.toString(),
            mode = SourceMode.FOLLOW,
            invalid = InvalidPolicy.FAIL
        )

        val records = mutableListOf<ru.hse.logs.model.LogRecord>()
        val firstRecord = kotlinx.coroutines.CompletableDeferred<Unit>()
        val secondRecord = kotlinx.coroutines.CompletableDeferred<Unit>()


        val job = launch {
            FileLogSource(config).records().collect { record ->
                records.add(record)

                when (records.size) {
                    1 -> firstRecord.complete(Unit)
                    2 -> secondRecord.complete(Unit)
                }
            }
        }

        try {
            kotlinx.coroutines.withTimeout(2_000) {
                firstRecord.await()
            }

            java.nio.file.Files.writeString(
                file,
                """{"level":"ERROR","message":"Second"}""",
                java.nio.file.StandardOpenOption.APPEND
            )

            kotlinx.coroutines.delay(300)

            assertEquals(1, records.size)

            java.nio.file.Files.writeString(
                file,
                "\n",
                java.nio.file.StandardOpenOption.APPEND
            )

            kotlinx.coroutines.withTimeout(2_000) {
                secondRecord.await()
            }

            assertEquals(2, records.size)
            assertEquals(1L, records[0].recordNumber)
            assertEquals(2L, records[1].recordNumber)
            assertEquals(1L, records[0].lineNumber)
            assertEquals(2L, records[1].lineNumber)
        } finally {
            job.cancel()
            job.join()
            java.nio.file.Files.deleteIfExists(file)
        }

    }
}
