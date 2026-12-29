package ru.hse.logs.reports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds

class ReportsDslTest {

    @Test
    fun `builds report with all settings`() {
        val config = reports {
            report("statistics") {
                analyzers(ALL)
                variables(ALL)
                counters(ALL)
                every(10.seconds)
                stderr()
            }
        }

        val report = config.reports.single()

        assertEquals("statistics", report.name)
        assertEquals(NameSelection.All, report.analyzers)
        assertEquals(NameSelection.All, report.variables)
        assertEquals(NameSelection.All, report.counters)
        assertEquals(
            ReportTrigger.Every(10.seconds),
            report.trigger
        )
        assertEquals(
            ReportDestination.Stderr,
            report.destination
        )
    }

    @Test
    fun `builds report with selected names`() {
        val config = reports {
            report("errors") {
                analyzers("errors", "slow_requests")
                counters("services")
                afterEach(1000)
                file("reports/errors.txt")
            }
        }

        val report = config.reports.single()

        assertEquals(
            NameSelection.Names(listOf("errors", "slow_requests")),
            report.analyzers
        )
        assertEquals(
            NameSelection.Names(listOf("services")),
            report.counters
        )
        assertEquals(null, report.variables)
        assertEquals(
            ReportTrigger.AfterEach(1000),
            report.trigger
        )
        assertEquals(
            ReportDestination.File("reports/errors.txt"),
            report.destination
        )
    }

    @Test
    fun `rejects report without analyzer selection`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    every(10.seconds)
                    stdout()
                }
            }
        }
    }

    @Test
    fun `rejects report without trigger`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    stdout()
                }
            }
        }
    }

    @Test
    fun `rejects report without destination`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    every(10.seconds)
                }
            }
        }
    }

    @Test
    fun `rejects duplicate report names`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    every(10.seconds)
                    stdout()
                }

                report("test") {
                    analyzers(ALL)
                    every(20.seconds)
                    stderr()
                }
            }
        }
    }

    @Test
    fun `rejects duplicate analyzer selection`() {
        assertFailsWith<IllegalStateException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    analyzers("errors")
                }
            }
        }
    }

    @Test
    fun `rejects duplicate trigger`() {
        assertFailsWith<IllegalStateException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    every(10.seconds)
                    afterEach(100)
                }
            }
        }
    }

    @Test
    fun `rejects duplicate destination`() {
        assertFailsWith<IllegalStateException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    every(10.seconds)
                    stdout()
                    stderr()
                }
            }
        }
    }

    @Test
    fun `rejects non positive interval`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    every((-1).seconds)
                }
            }
        }
    }

    @Test
    fun `rejects zero afterEach`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    afterEach(0)
                }
            }
        }
    }

    @Test
    fun `rejects empty names`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    analyzers("")
                }
            }
        }
    }

    @Test
    fun `rejects empty file path`() {
        assertFailsWith<IllegalArgumentException> {
            reports {
                report("test") {
                    analyzers(ALL)
                    every(10.seconds)
                    file("")
                }
            }
        }
    }
}
