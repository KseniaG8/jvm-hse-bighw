package ru.hse.logs.analyzers

class AnalyzerExecutionException(
    val analyzerName: String,
    val phase: String,
    val ruleName: String? = null,
    val sourceName: String? = null,
    val recordNumber: Long? = null,
    val lineNumber: Long? = null,
    cause: Throwable
) : RuntimeException(
    buildString {
        append("Ошибка анализатора '$analyzerName'")
        append(", фаза: $phase")

        ruleName?.let {
            append(", правило: $it")
        }

        sourceName?.let {
            append(", источник: $it")
        }

        recordNumber?.let {
            append(", запись: $it")
        }

        lineNumber?.let {
            append(", строка: $it")
        }
    },
    cause
)
