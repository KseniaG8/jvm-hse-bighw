package ru.hse.logs.model

data class LogRecord(
    val sourceName: String,
    val recordNumber: Long,
    val fields: Map<String, FieldValue>,
    val lineNumber: Long? = null
) {
    operator fun get(name: String): FieldValue {
        return fields[name] ?: FieldValue.Null
    }
}
