package ru.hse.logs.sources

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Duration

class SourcesDslTest {

    @Test
    fun `creates file and http sources`() {
        val config = sources {
            file("application") {
                path = "logs/app.log"
                mode = FOLLOW
                invalid = SKIP
            }

            http("billing") {
                url = "http://localhost:8080/logs"
                poll = 2.seconds
                timeout = 5.seconds
                retry {
                    attempts = 3
                    delay = 1.seconds
                }
                maxResponseBytes = 1048576
                invalid = FAIL
            }
        }

        assertEquals(2, config.sources.size)
        assertEquals("application", config.sources[0].name)
        assertEquals("billing", config.sources[1].name)
    }

    @Test
    fun `rejects duplicate source names`() {
        assertFailsWith<IllegalArgumentException> {
            sources {
                file("application") {
                    path = "logs/app.log"
                    mode = ONCE
                    invalid = FAIL
                }

                file("application") {
                    path = "logs/other.log"
                    mode = ONCE
                    invalid = FAIL
                }
            }
        }
    }

    @Test
    fun `rejects missing file path`() {
        assertFailsWith<IllegalArgumentException> {
            sources {
                file("application") {
                    mode = ONCE
                    invalid = FAIL
                }
            }
        }
    }

    @Test
    fun `rejects invalid http url`() {
        assertFailsWith<IllegalArgumentException> {
            sources {
                http("billing") {
                    url = "not-a-url"
                    poll = 2.seconds
                    timeout = 5.seconds
                    maxResponseBytes = 1048576
                    invalid = FAIL
                }
            }
        }
    }

    @Test
    fun `accepts zero retry attempts`() {
        val config = sources {
            http("billing") {
                url = "http://localhost:8080/logs"
                poll = 2.seconds
                timeout = 5.seconds
                retry {
                    attempts = 0
                    delay = 1.seconds
                }
                maxResponseBytes = 1048576
                invalid = FAIL
            }
        }

        val source = config.sources.single() as HttpSourceConfig
        assertEquals(0, source.retry?.attempts)
    }

    @Test
    fun `rejects non-positive poll interval`() {
        assertFailsWith<IllegalArgumentException> {
            sources {
                http("billing") {
                    url = "http://localhost:8080/logs"
                    poll = Duration.ZERO
                    timeout = 5.seconds
                    maxResponseBytes = 1048576
                    invalid = FAIL
                }
            }
        }
    }

    @Test
    fun `rejects non-positive retry delay`() {
        assertFailsWith<IllegalArgumentException> {
            sources {
                http("billing") {
                    url = "http://localhost:8080/logs"
                    poll = 2.seconds
                    timeout = 5.seconds
                    retry {
                        attempts = 3
                        delay = Duration.ZERO
                    }
                    maxResponseBytes = 1048576
                    invalid = FAIL
                }
            }
        }
    }

    @Test
    fun `accepts uppercase http scheme`() {
        val config = sources {
            http("billing") {
                url = "HTTP://localhost:8080/logs"
                poll = 2.seconds
                timeout = 5.seconds
                maxResponseBytes = 1048576
                invalid = FAIL
            }
        }

        assertEquals(1, config.sources.size)
    }
}
