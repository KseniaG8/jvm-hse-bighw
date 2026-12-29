package ru.hse.logs.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ru.hse.logs.model.JsonParser
import ru.hse.logs.model.LogRecord
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import kotlin.time.Duration
import kotlinx.coroutines.delay
import java.io.IOException

class HttpLogSource(
    private val config: HttpSourceConfig
) {
    private class RetryableHttpException(
        message: String
    ) : RuntimeException(message)

    private val client = HttpClient.newBuilder()
        .connectTimeout(config.timeout.toJavaDuration())
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    private data class HttpPage(
        val records: List<LogRecord>,
        val nextCursor: String?,
        val done: Boolean
    )

    fun records(): Flow<LogRecord> = flow {
        var cursor: String? = null
        var nextRecordNumber = 1L

        while (true) {
            val page = requestPageWithRetry(
                cursor = cursor,
                firstRecordNumber = nextRecordNumber
            )

            for (record in page.records) {
                emit(record)
                nextRecordNumber++
            }

            if (page.done) {
                break
            }

            cursor = page.nextCursor
            delay(config.poll)
        }
    }.flowOn(Dispatchers.IO)

    private fun requestPage(
        cursor: String?,
        firstRecordNumber: Long
    ): HttpPage {
        val request = HttpRequest.newBuilder()
            .uri(buildRequestUri(cursor))
            .timeout(config.timeout.toJavaDuration())
            .GET()
            .build()

        val response = client.send(
            request,
            HttpResponse.BodyHandlers.ofInputStream()
        )

        if (response.statusCode() != 200) {
            response.body().close()

            val statusCode = response.statusCode()
            val message =
                "Источник '${config.name}': HTTP-ответ $statusCode"

            if (statusCode == 429 || statusCode in 500..599) {
                throw RetryableHttpException(message)
            }

            throw IllegalStateException(message)
        }

        val responseBytes = response.body().use { input ->
            readLimitedResponse(input)
        }

        val json = try {
            Json.parseToJsonElement(
                String(responseBytes, StandardCharsets.UTF_8)
            )
        } catch (exception: Exception) {
            throw IllegalArgumentException(
                "Источник '${config.name}': некорректный JSON-ответ",
                exception
            )
        }

        val envelope = json as? JsonObject
            ?: throw IllegalArgumentException(
                "Источник '${config.name}': ответ должен быть JSON-объектом"
            )

        val recordsElement = envelope["records"] as? JsonArray
            ?: throw IllegalArgumentException(
                "Источник '${config.name}': поле records должно быть массивом"
            )

        val done = (envelope["done"] as? JsonPrimitive)?.booleanOrNull
            ?: throw IllegalArgumentException(
                "Источник '${config.name}': поле done должно быть boolean"
            )

        val nextCursor = when {
            done -> {
                when (val value = envelope["nextCursor"]) {
                    null, JsonNull -> null
                    is JsonPrimitive -> {
                        if (value.isString) {
                            value.content
                        } else {
                            throw IllegalArgumentException(
                                "Источник '${config.name}': nextCursor должен быть строкой или null"
                            )
                        }
                    }
                    else -> throw IllegalArgumentException(
                        "Источник '${config.name}': nextCursor должен быть строкой или null"
                    )
                }
            }

            else -> {
                val value = envelope["nextCursor"] as? JsonPrimitive
                if (value != null && value.isString) {
                    value.content
                } else {
                    throw IllegalArgumentException(
                        "Источник '${config.name}': при done=false поле nextCursor должно быть строкой"
                    )
                }
            }
        }

        val records = mutableListOf<LogRecord>()
        var recordNumber = firstRecordNumber

        for ((index, element) in recordsElement.withIndex()) {
            val record = try {
                JsonParser.parseRecord(
                    element = element,
                    sourceName = config.name,
                    recordNumber = recordNumber
                )
            } catch (exception: Exception) {
                val message =
                    "Источник '${config.name}', запись ${index + 1}: " +
                            "некорректная запись: ${exception.message}"

                when (config.invalid) {
                    InvalidPolicy.FAIL -> throw IllegalArgumentException(
                        message,
                        exception
                    )

                    InvalidPolicy.SKIP -> {
                        System.err.println(message)
                        null
                    }
                }
            }

            if (record != null) {
                records.add(record)
                recordNumber++
            }
        }

        return HttpPage(
            records = records,
            nextCursor = nextCursor,
            done = done
        )
    }

    private suspend fun requestPageWithRetry(
        cursor: String?,
        firstRecordNumber: Long
    ): HttpPage {
        val retryConfig = config.retry
        val maxAttempts = retryConfig?.attempts ?: 0
        var retries = 0

        while (true) {
            try {
                return requestPage(
                    cursor = cursor,
                    firstRecordNumber = firstRecordNumber
                )
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                throw exception
            } catch (exception: Exception) {
                val isRetryable =
                    exception is IOException ||
                            exception is RetryableHttpException

                if (!isRetryable || retries >= maxAttempts) {
                    throw exception
                }

                retries++
                delay(retryConfig!!.delay)
            }
        }
    }

    private fun buildRequestUri(cursor: String?): URI {
        val uri = URI(config.url)

        val queryWithoutCursor = uri.rawQuery
            ?.split("&")
            ?.filterNot { it.substringBefore("=") == "cursor" }
            ?.joinToString("&")
            .orEmpty()

        val newQuery = if (cursor == null) {
            queryWithoutCursor
        } else {
            val encodedCursor = URLEncoder.encode(
                cursor,
                StandardCharsets.UTF_8
            )

            if (queryWithoutCursor.isEmpty()) {
                "cursor=$encodedCursor"
            } else {
                "$queryWithoutCursor&cursor=$encodedCursor"
            }
        }

        val queryPart = if (newQuery.isEmpty()) "" else "?$newQuery"
        val fragmentPart = uri.rawFragment?.let { "#$it" }.orEmpty()

        return URI(
            "${uri.scheme}://${uri.rawAuthority}${uri.rawPath.orEmpty()}" +
                    queryPart + fragmentPart
        )
    }

    private fun readLimitedResponse(input: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var totalBytes = 0L

        while (true) {
            val remaining = config.maxResponseBytes.toLong() - totalBytes
            val bytesToRead = minOf(buffer.size.toLong(), remaining + 1).toInt()

            val bytesRead = input.read(buffer, 0, bytesToRead)

            if (bytesRead < 0) {
                break
            }

            if (bytesRead > remaining) {
                throw IllegalArgumentException(
                    "Источник '${config.name}': размер HTTP-ответа превышает " +
                            "maxResponseBytes (${config.maxResponseBytes})"
                )
            }

            output.write(buffer, 0, bytesRead)
            totalBytes += bytesRead
        }

        return output.toByteArray()
    }

    private fun Duration.toJavaDuration(): java.time.Duration =
        java.time.Duration.ofNanos(inWholeNanoseconds)
}