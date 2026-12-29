package ru.hse.logs.sources

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.test.assertFailsWith
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import ru.hse.logs.model.FieldValue

class HttpLogSourceTest {

    @Test
    fun `reads all pages from http server`() = runBlocking {
        val config = HttpSourceConfig(
            name = "test-http",
            url = "http://127.0.0.1:8080/logs",
            poll = 1.seconds,
            timeout = 5.seconds,
            retry = null,
            maxResponseBytes = 1_048_576,
            invalid = InvalidPolicy.FAIL
        )

        val records = HttpLogSource(config).records().toList()

        assertEquals(6, records.size)
        assertTrue(records.all { it.sourceName == "test-http" })
        assertEquals(
            listOf(1L, 2L, 3L, 4L, 5L, 6L),
            records.map { it.recordNumber }
        )
    }


    @Test
    fun `retries after temporary http error`() = runBlocking {
        val requestCount = AtomicInteger(0)

        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            val attempt = requestCount.incrementAndGet()

            val statusCode: Int
            val response: String

            if (attempt == 1) {
                statusCode = 503
                response = """{"error":"Service unavailable"}"""
            } else {
                statusCode = 200
                response = """
                    {
                        "records": [
                            {"level": "INFO", "message": "Recovered"}
                        ],
                        "nextCursor": null,
                        "done": true
                    }
                """.trimIndent()
            }

            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(statusCode, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "retry-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = RetryConfig(
                    attempts = 1,
                    delay = 50.milliseconds
                ),
                maxResponseBytes = 1_048_576,
                invalid = InvalidPolicy.FAIL
            )

            val records = HttpLogSource(config).records().toList()

            assertEquals(2, requestCount.get())
            assertEquals(1, records.size)
            assertEquals("retry-test", records[0].sourceName)
            assertEquals(1L, records[0].recordNumber)
        } finally {
            server.stop(0)
        }
    }


    @Test
    fun `fails after all retry attempts are exhausted`() = runBlocking {
        val requestCount = AtomicInteger(0)

        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            requestCount.incrementAndGet()

            val response = """{"error":"Service unavailable"}"""
            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(503, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "retry-failure-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = RetryConfig(
                    attempts = 1,
                    delay = 50.milliseconds
                ),
                maxResponseBytes = 1_048_576,
                invalid = InvalidPolicy.FAIL
            )

            assertFailsWith<RuntimeException> {
                HttpLogSource(config).records().toList()
            }

            assertEquals(2, requestCount.get())
        } finally {
            server.stop(0)
        }
    }


    @Test
    fun `stops after all retry attempts are exhausted`() = runBlocking {
        val requestCount = AtomicInteger(0)

        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            requestCount.incrementAndGet()

            val response = """{"error":"Service unavailable"}"""
            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(503, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "retry-limit-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = RetryConfig(
                    attempts = 2,
                    delay = 50.milliseconds
                ),
                maxResponseBytes = 1_048_576,
                invalid = InvalidPolicy.FAIL
            )

            assertFailsWith<RuntimeException> {
                HttpLogSource(config).records().toList()
            }

            assertEquals(3, requestCount.get())
        } finally {
            server.stop(0)
        }
    }


    @Test
    fun `does not retry client errors`() = runBlocking {
        val requestCount = AtomicInteger(0)

        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            requestCount.incrementAndGet()

            val response = """{"error":"Bad request"}"""
            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(400, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "client-error-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = RetryConfig(
                    attempts = 3,
                    delay = 50.milliseconds
                ),
                maxResponseBytes = 1_048_576,
                invalid = InvalidPolicy.FAIL
            )

            assertFailsWith<IllegalStateException> {
                HttpLogSource(config).records().toList()
            }

            assertEquals(1, requestCount.get())
        } finally {
            server.stop(0)
        }
    }


    @Test
    fun `fails when http response exceeds size limit`() = runBlocking {
        val requestCount = AtomicInteger(0)

        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            requestCount.incrementAndGet()

            val response = """
                {
                    "records": [
                        {"level": "INFO", "message": "This response is too large"}
                    ],
                    "nextCursor": null,
                    "done": true
                }
            """.trimIndent()

            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "oversized-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = RetryConfig(
                    attempts = 3,
                    delay = 50.milliseconds
                ),
                maxResponseBytes = 20,
                invalid = InvalidPolicy.FAIL
            )

            val exception = assertFailsWith<IllegalArgumentException> {
                HttpLogSource(config).records().toList()
            }

            assertTrue(exception.message!!.contains("maxResponseBytes"))
            assertEquals(1, requestCount.get())
        } finally {
            server.stop(0)
        }
    }


    @Test
    fun `does not skip invalid http envelope`() = runBlocking {
        val requestCount = AtomicInteger(0)

        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            requestCount.incrementAndGet()

            val response = """
                {
                    "nextCursor": null,
                    "done": true
                }
            """.trimIndent()

            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "invalid-envelope-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = RetryConfig(
                    attempts = 3,
                    delay = 50.milliseconds
                ),
                maxResponseBytes = 1_048_576,
                invalid = InvalidPolicy.SKIP
            )

            val exception = assertFailsWith<IllegalArgumentException> {
                HttpLogSource(config).records().toList()
            }

            assertTrue(exception.message!!.contains("records"))
            assertEquals(1, requestCount.get())
        } finally {
            server.stop(0)
        }
    }


    @Test
    fun `skips invalid records in http response`() = runBlocking {
        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            val response = """
                {
                    "records": [
                        {"level": "INFO", "message": "First"},
                        {"level": "ERROR", "details": {"code": 500}},
                        {"level": "WARN", "message": "Third"}
                    ],
                    "nextCursor": null,
                    "done": true
                }
            """.trimIndent()

            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "skip-record-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = null,
                maxResponseBytes = 1_048_576,
                invalid = InvalidPolicy.SKIP
            )

            val records = HttpLogSource(config).records().toList()

            assertEquals(2, records.size)
            assertEquals(listOf(1L, 2L), records.map { it.recordNumber })
        } finally {
            server.stop(0)
        }
    }


    @Test
    fun `fails on invalid records in http response`() = runBlocking {
        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            val response = """
                {
                    "records": [
                        {"level": "INFO", "message": "First"},
                        {"level": "ERROR", "details": {"code": 500}},
                        {"level": "WARN", "message": "Third"}
                    ],
                    "nextCursor": null,
                    "done": true
                }
            """.trimIndent()

            val bytes = response.toByteArray(Charsets.UTF_8)

            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "fail-record-test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 1.seconds,
                timeout = 5.seconds,
                retry = null,
                maxResponseBytes = 1_048_576,
                invalid = InvalidPolicy.FAIL
            )

            val exception = assertFailsWith<IllegalArgumentException> {
                HttpLogSource(config).records().toList()
            }

            assertTrue(exception.message!!.contains("запись 2"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `encodes special characters in cursor`() {
        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        val expectedCursor = "a +?=&/привет"
        val receivedCursor = AtomicReference<String?>(null)
        val requestCount = AtomicInteger(0)

        server.createContext("/logs") { exchange ->
            val requestNumber = requestCount.incrementAndGet()

            if (requestNumber == 1) {
                val response = """
                {
                    "records": [
                        {"message": "first"}
                    ],
                    "nextCursor": "$expectedCursor",
                    "done": false
                }
            """.trimIndent()

                val bytes = response.toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } else {
                val rawQuery = exchange.requestURI.rawQuery.orEmpty()
                val encodedCursor = rawQuery
                    .split("&")
                    .firstOrNull { it.startsWith("cursor=") }
                    ?.substringAfter("cursor=")

                receivedCursor.set(
                    encodedCursor?.let {
                        URLDecoder.decode(it, StandardCharsets.UTF_8)
                    }
                )

                val response = """
                {
                    "records": [
                        {"message": "second"}
                    ],
                    "nextCursor": null,
                    "done": true
                }
            """.trimIndent()

                val bytes = response.toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 10.milliseconds,
                timeout = 2.seconds,
                retry = null,
                maxResponseBytes = 10_000,
                invalid = InvalidPolicy.FAIL
            )

            val records = runBlocking {
                HttpLogSource(config).records().toList()
            }

            assertEquals(2, records.size)
            assertEquals(expectedCursor, receivedCursor.get())
            assertEquals(2, requestCount.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `continues polling after empty page`() {
        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )
        val requestCount = AtomicInteger(0)

        server.createContext("/logs") { exchange ->
            val requestNumber = requestCount.incrementAndGet()

            val response = if (requestNumber == 1) {
                """
                {
                    "records": [],
                    "nextCursor": "next-page",
                    "done": false
                }
            """.trimIndent()
            } else {
                """
                {
                    "records": [
                        {"message": "received"}
                    ],
                    "nextCursor": null,
                    "done": true
                }
            """.trimIndent()
            }

            val bytes = response.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 10.milliseconds,
                timeout = 2.seconds,
                retry = null,
                maxResponseBytes = 10_000,
                invalid = InvalidPolicy.FAIL
            )

            val records = runBlocking {
                HttpLogSource(config).records().toList()
            }

            assertEquals(1, records.size)
            assertEquals("received", (records.single()["message"] as FieldValue.Text).value)
            assertEquals(2, requestCount.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `fails when nextCursor is missing and done is false`() {
        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            val response = """
            {
                "records": [],
                "done": false
            }
        """.trimIndent()

            val bytes = response.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 10.milliseconds,
                timeout = 2.seconds,
                retry = null,
                maxResponseBytes = 10_000,
                invalid = InvalidPolicy.FAIL
            )

            val exception = assertFailsWith<IllegalArgumentException> {
                runBlocking {
                    HttpLogSource(config).records().toList()
                }
            }

            assertTrue(exception.message!!.contains("nextCursor"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `fails when nextCursor is not a string and done is false`() {
        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )

        server.createContext("/logs") { exchange ->
            val response = """
            {
                "records": [],
                "nextCursor": 123,
                "done": false
            }
        """.trimIndent()

            val bytes = response.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 10.milliseconds,
                timeout = 2.seconds,
                retry = null,
                maxResponseBytes = 10_000,
                invalid = InvalidPolicy.FAIL
            )

            val exception = assertFailsWith<IllegalArgumentException> {
                runBlocking {
                    HttpLogSource(config).records().toList()
                }
            }

            assertTrue(exception.message!!.contains("nextCursor"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `stops immediately when done is true`() {
        val server = HttpServer.create(
            InetSocketAddress("127.0.0.1", 0),
            0
        )
        val requestCount = AtomicInteger(0)

        server.createContext("/logs") { exchange ->
            requestCount.incrementAndGet()

            val response = """
            {
                "records": [
                    {"message": "last"}
                ],
                "done": true
            }
        """.trimIndent()

            val bytes = response.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()

        try {
            val config = HttpSourceConfig(
                name = "test",
                url = "http://127.0.0.1:${server.address.port}/logs",
                poll = 10.milliseconds,
                timeout = 2.seconds,
                retry = null,
                maxResponseBytes = 10_000,
                invalid = InvalidPolicy.FAIL
            )

            val records = runBlocking {
                HttpLogSource(config).records().toList()
            }

            assertEquals(1, records.size)
            assertEquals("last", (records.single()["message"] as FieldValue.Text).value)
            assertEquals(1, requestCount.get())
        } finally {
            server.stop(0)
        }
    }
}
