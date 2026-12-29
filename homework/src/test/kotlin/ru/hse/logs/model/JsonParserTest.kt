package ru.hse.logs.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JsonParserTest {

    @Test
    fun `parses all supported field types`() {
        val json = Json.parseToJsonElement(
            """
            {
                "level": "ERROR",
                "duration": 1500,
                "active": true,
                "message": null
            }
            """.trimIndent()
        )

        val record = JsonParser.parseRecord(
            element = json,
            sourceName = "application",
            recordNumber = 1,
            lineNumber = 5
        )

        assertEquals(FieldValue.Text("ERROR"), record["level"])
        assertEquals(FieldValue.Number(1500.0), record["duration"])
        assertEquals(FieldValue.Logical(true), record["active"])
        assertEquals(FieldValue.Null, record["message"])
        assertEquals(FieldValue.Null, record["missing"])

        assertEquals("application", record.sourceName)
        assertEquals(1L, record.recordNumber)
        assertEquals(5L, record.lineNumber)
    }

    @Test
    fun `parses negative and fractional numbers`() {
        val json = Json.parseToJsonElement(
            """{"a": -10, "b": 2.5}"""
        )

        val record = JsonParser.parseRecord(
            json,
            "test",
            1
        )

        assertEquals(FieldValue.Number(-10.0), record["a"])
        assertEquals(FieldValue.Number(2.5), record["b"])
    }

    @Test
    fun `rejects nested objects`() {
        val json = Json.parseToJsonElement(
            """{"data": {"value": 10}}"""
        )

        assertFailsWith<IllegalArgumentException> {
            JsonParser.parseRecord(json, "test", 1)
        }
    }

    @Test
    fun `rejects arrays`() {
        val json = Json.parseToJsonElement(
            """{"values": [1, 2, 3]}"""
        )

        assertFailsWith<IllegalArgumentException> {
            JsonParser.parseRecord(json, "test", 1)
        }
    }

    @Test
    fun `rejects non-object JSON`() {
        val json = Json.parseToJsonElement(
            """["ERROR", 1500]"""
        )

        assertFailsWith<IllegalArgumentException> {
            JsonParser.parseRecord(json, "test", 1)
        }
    }
}
