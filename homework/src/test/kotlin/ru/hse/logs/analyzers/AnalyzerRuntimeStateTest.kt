package ru.hse.logs.analyzers

import kotlin.test.Test
import kotlin.test.assertEquals

class AnalyzerRuntimeStateTest {

    @Test
    fun `print adds analyzer name and separates values with tabs`() {
        val output = mutableListOf<String>()
        val state = AnalyzerRuntimeState("errors", output::add)

        state.print("ERROR", "database", 42)

        assertEquals(
            listOf("errors\tERROR\tdatabase\t42"),
            output
        )
    }

    @Test
    fun `print converts null to text null`() {
        val output = mutableListOf<String>()
        val state = AnalyzerRuntimeState("errors", output::add)

        state.print("message", null)

        assertEquals(
            listOf("errors\tmessage\tnull"),
            output
        )
    }

    @Test
    fun `countBy counts occurrences by key`() {
        val output = mutableListOf<String>()
        val state = AnalyzerRuntimeState("errors", output::add)

        state.countBy("services", "api")
        state.countBy("services", "database")
        state.countBy("services", "api")

        state.report("services")

        assertEquals(
            listOf(
                "errors\tservices\tapi\t2",
                "errors\tservices\tdatabase\t1"
            ),
            output
        )
    }

    @Test
    fun `report does nothing for empty counter`() {
        val output = mutableListOf<String>()
        val state = AnalyzerRuntimeState("errors", output::add)

        state.report("services")

        assertEquals(emptyList(), output)
    }

    @Test
    fun `different counters are independent`() {
        val output = mutableListOf<String>()
        val state = AnalyzerRuntimeState("errors", output::add)

        state.countBy("services", "api")
        state.countBy("levels", "ERROR")

        state.report("services")
        state.report("levels")

        assertEquals(
            listOf(
                "errors\tservices\tapi\t1",
                "errors\tlevels\tERROR\t1"
            ),
            output
        )
    }

    @Test
    fun `counter names cannot be blank`() {
        val state = AnalyzerRuntimeState("errors") {}

        kotlin.test.assertFailsWith<IllegalArgumentException> {
            state.countBy("", "api")
        }
    }
}