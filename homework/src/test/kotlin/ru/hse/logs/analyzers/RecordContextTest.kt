package ru.hse.logs.analyzers

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import ru.hse.logs.model.FieldValue
import ru.hse.logs.model.LogRecord

class RecordContextTest {

    private fun createContext(): RecordContext {
        val record = LogRecord(
            sourceName = "test",
            recordNumber = 1,
            fields = mapOf(
                "message" to FieldValue.Text("Something happened"),
                "duration" to FieldValue.Number(1250.0),
                "success" to FieldValue.Logical(true),
                "nullable" to FieldValue.Null
            )
        )

        return RecordContext(record)
    }

    @Test
    fun `reads field using operator`() {
        val context = createContext()

        assertEquals(
            FieldValue.Text("Something happened"),
            context.R["message"]
        )
    }

    @Test
    fun `reads string`() {
        val context = createContext()

        assertEquals(
            "Something happened",
            context.R.string("message")
        )
    }

    @Test
    fun `reads number`() {
        val context = createContext()

        assertEquals(
            1250.0,
            context.R.number("duration")
        )
    }

    @Test
    fun `reads boolean`() {
        val context = createContext()

        assertEquals(
            true,
            context.R.boolean("success")
        )
    }

    @Test
    fun `returns null for missing or null string`() {
        val context = createContext()

        assertEquals(null, context.R.stringOrNull("missing"))
        assertEquals(null, context.R.stringOrNull("nullable"))
    }

    @Test
    fun `returns null for missing or null number`() {
        val context = createContext()

        assertEquals(null, context.R.numberOrNull("missing"))
        assertEquals(null, context.R.numberOrNull("nullable"))
    }

    @Test
    fun `returns null for missing or null boolean`() {
        val context = createContext()

        assertEquals(null, context.R.booleanOrNull("missing"))
        assertEquals(null, context.R.booleanOrNull("nullable"))
    }

    @Test
    fun `throws exception for wrong field type`() {
        val context = createContext()

        assertFailsWith<IllegalArgumentException> {
            context.R.string("duration")
        }

        assertFailsWith<IllegalArgumentException> {
            context.R.number("message")
        }

        assertFailsWith<IllegalArgumentException> {
            context.R.boolean("duration")
        }
    }

    @Test
    fun `orNull methods also reject wrong field type`() {
        val context = createContext()

        assertFailsWith<IllegalArgumentException> {
            context.R.stringOrNull("duration")
        }

        assertFailsWith<IllegalArgumentException> {
            context.R.numberOrNull("message")
        }

        assertFailsWith<IllegalArgumentException> {
            context.R.booleanOrNull("duration")
        }
    }
}