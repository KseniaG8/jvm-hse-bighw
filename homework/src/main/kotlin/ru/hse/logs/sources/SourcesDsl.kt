package ru.hse.logs.sources

import java.net.URI
import kotlin.time.Duration

enum class SourceMode {
    ONCE,
    FOLLOW
}

enum class InvalidPolicy {
    FAIL,
    SKIP
}

val ONCE = SourceMode.ONCE
val FOLLOW = SourceMode.FOLLOW

val FAIL = InvalidPolicy.FAIL
val SKIP = InvalidPolicy.SKIP

sealed interface SourceConfig {
    val name: String
}

data class FileSourceConfig(
    override val name: String,
    val path: String,
    val mode: SourceMode,
    val invalid: InvalidPolicy
) : SourceConfig

data class HttpSourceConfig(
    override val name: String,
    val url: String,
    val poll: Duration,
    val timeout: Duration,
    val retry: RetryConfig?,
    val maxResponseBytes: Int,
    val invalid: InvalidPolicy
) : SourceConfig

data class RetryConfig(
    val attempts: Int,
    val delay: Duration
)

data class SourcesConfig(
    val sources: List<SourceConfig>
)

class RetryBuilder {
    var attempts: Int? = null
    var delay: Duration? = null

    fun build(): RetryConfig {
        val actualAttempts = requireNotNull(attempts) {
            "В retry не задан параметр attempts"
        }

        val actualDelay = requireNotNull(delay) {
            "В retry не задан параметр delay"
        }

        require(actualAttempts >= 0) {
            "Параметр attempts не может быть отрицательным"
        }

        require(actualDelay > Duration.ZERO) {
            "Параметр delay должен быть положительным"
        }

        return RetryConfig(
            attempts = actualAttempts,
            delay = actualDelay
        )
    }
}

class FileSourceBuilder {
    var path: String? = null
    var mode: SourceMode? = null
    var invalid: InvalidPolicy? = null

    fun build(name: String): FileSourceConfig {
        require(name.isNotBlank()) {
            "Имя файлового источника не может быть пустым"
        }

        val actualPath = requireNotNull(path) {
            "Источник '$name': не задан параметр path"
        }

        require(actualPath.isNotBlank()) {
            "Источник '$name': параметр path не может быть пустым"
        }

        val actualMode = requireNotNull(mode) {
            "Источник '$name': не задан параметр mode"
        }

        val actualInvalid = requireNotNull(invalid) {
            "Источник '$name': не задан параметр invalid"
        }

        return FileSourceConfig(
            name = name,
            path = actualPath,
            mode = actualMode,
            invalid = actualInvalid
        )
    }
}

class HttpSourceBuilder {
    var url: String? = null
    var poll: Duration? = null
    var timeout: Duration? = null
    var maxResponseBytes: Int? = null
    var invalid: InvalidPolicy? = null

    private var retryBuilder: RetryBuilder? = null

    fun retry(block: RetryBuilder.() -> Unit) {
        require(retryBuilder == null) {
            "Повторный блок retry не допускается"
        }

        retryBuilder = RetryBuilder().apply(block)
    }

    fun build(name: String): HttpSourceConfig {
        require(name.isNotBlank()) {
            "Имя HTTP-источника не может быть пустым"
        }

        val actualUrl = requireNotNull(url) {
            "Источник '$name': не задан параметр url"
        }

        val parsedUrl = try {
            URI(actualUrl)
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "Источник '$name': некорректный параметр url",
                e
            )
        }

        val scheme = parsedUrl.scheme?.lowercase()

        require(scheme in listOf("http", "https") && parsedUrl.host != null) {
            "Источник '$name': параметр url должен содержать корректный HTTP/HTTPS адрес"
        }

        val actualPoll = requireNotNull(poll) {
            "Источник '$name': не задан параметр poll"
        }

        require(actualPoll > Duration.ZERO) {
            "Источник '$name': poll должен быть положительным"
        }

        val actualTimeout = requireNotNull(timeout) {
            "Источник '$name': не задан параметр timeout"
        }

        require(actualTimeout > Duration.ZERO) {
            "Источник '$name': timeout должен быть положительным"
        }

        val actualMaxResponseBytes =
            requireNotNull(maxResponseBytes) {
                "Источник '$name': не задан параметр maxResponseBytes"
            }

        require(actualMaxResponseBytes > 0) {
            "Источник '$name': maxResponseBytes должен быть положительным"
        }

        val actualInvalid = requireNotNull(invalid) {
            "Источник '$name': не задан параметр invalid"
        }

        return HttpSourceConfig(
            name = name,
            url = actualUrl,
            poll = actualPoll,
            timeout = actualTimeout,
            retry = retryBuilder?.build(),
            maxResponseBytes = actualMaxResponseBytes,
            invalid = actualInvalid
        )
    }
}

class SourcesBuilder {
    private val sources = mutableListOf<SourceConfig>()

    fun file(
        name: String,
        block: FileSourceBuilder.() -> Unit
    ) {
        val builder = FileSourceBuilder().apply(block)
        sources += builder.build(name)
    }

    fun http(
        name: String,
        block: HttpSourceBuilder.() -> Unit
    ) {
        val builder = HttpSourceBuilder().apply(block)
        sources += builder.build(name)
    }

    fun build(): SourcesConfig {
        val names = sources.map { it.name }

        require(names.size == names.toSet().size) {
            "Имена источников должны быть уникальными"
        }

        return SourcesConfig(sources.toList())
    }
}

fun sources(
    block: SourcesBuilder.() -> Unit
): SourcesConfig {
    return SourcesBuilder().apply(block).build()
}
