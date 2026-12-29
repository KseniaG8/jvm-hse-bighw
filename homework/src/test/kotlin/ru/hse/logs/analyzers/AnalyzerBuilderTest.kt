package ru.hse.logs.analyzers

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AnalyzerBuilderTest {

    @Test
    fun `builds analyzer with rule`() {
        val config = analyzers {
            analyzer("errors") {
                on("count-errors") {
                    R.stringOrNull("level") == "ERROR"
                } action {
                    print(R["level"])
                }
            }
        }

        assertEquals(1, config.analyzers.size)
        assertEquals("errors", config.analyzers[0].name)
        assertEquals(1, config.analyzers[0].rules.size)
        assertEquals("count-errors", config.analyzers[0].rules[0].eventName)
    }

    @Test
    fun `supports rule without condition`() {
        val config = analyzers {
            analyzer("all-records") {
                on("print-all") action {
                    print(R["message"])
                }
            }
        }

        assertEquals(1, config.analyzers[0].rules.size)
    }

    @Test
    fun `rejects duplicate analyzer names`() {
        assertFailsWith<IllegalArgumentException> {
            analyzers {
                analyzer("errors") {}
                analyzer("errors") {}
            }
        }
    }

    @Test
    fun `rejects duplicate rule names`() {
        assertFailsWith<IllegalArgumentException> {
            analyzers {
                analyzer("errors") {
                    on("same") action {}
                    on("same") action {}
                }
            }
        }
    }

    @Test
    fun `rejects duplicate variable names`() {
        assertFailsWith<IllegalArgumentException> {
            analyzers {
                analyzer("errors") {
                    variable("total", 0L)
                    variable("total", 1L)
                }
            }
        }
    }

    @Test
    fun `supports lifecycle blocks`() {
        val config = analyzers {
            analyzer("errors") {
                val total = variable("total", 0L)

                BEGIN {
                    print("Starting")
                }

                on("count") action {
                    total.value += 1
                }

                END {
                    print("Total", total.value)
                }
            }
        }

        assertEquals(1, config.analyzers.size)
        assertEquals(1, config.analyzers[0].rules.size)
    }
}