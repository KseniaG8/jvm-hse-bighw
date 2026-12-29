package ru.hse.logs.analyzers

import ru.hse.logs.model.FieldValue
import ru.hse.logs.model.LogRecord

class RecordContext(
    private val record: LogRecord
) {
    val R: RecordAccessor = RecordAccessor(record)
}

class RecordAccessor(
    private val record: LogRecord
) {
    operator fun get(name: String): FieldValue {
        return record[name]
    }

    fun string(name: String): String {
        return when (val value = record[name]) {
            is FieldValue.Text -> value.value
            else -> throw typeError(name, "строка", value)
        }
    }

    fun stringOrNull(name: String): String? {
        return when (val value = record[name]) {
            FieldValue.Null -> null
            is FieldValue.Text -> value.value
            else -> throw typeError(name, "строка", value)
        }
    }

    fun number(name: String): Double {
        return when (val value = record[name]) {
            is FieldValue.Number -> value.value
            else -> throw typeError(name, "число", value)
        }
    }

    fun numberOrNull(name: String): Double? {
        return when (val value = record[name]) {
            FieldValue.Null -> null
            is FieldValue.Number -> value.value
            else -> throw typeError(name, "число", value)
        }
    }

    fun boolean(name: String): Boolean {
        return when (val value = record[name]) {
            is FieldValue.Logical -> value.value
            else -> throw typeError(name, "логическое значение", value)
        }
    }

    fun booleanOrNull(name: String): Boolean? {
        return when (val value = record[name]) {
            FieldValue.Null -> null
            is FieldValue.Logical -> value.value
            else -> throw typeError(name, "логическое значение", value)
        }
    }

    private fun typeError(
        name: String,
        expected: String,
        actual: FieldValue
    ): IllegalArgumentException {
        val actualType = when (actual) {
            is FieldValue.Text -> "строка"
            is FieldValue.Number -> "число"
            is FieldValue.Logical -> "логическое значение"
            FieldValue.Null -> "null"
        }

        return IllegalArgumentException(
            "Поле '$name': ожидался тип '$expected', " +
                    "получен '$actualType'"
        )
    }
}