package ru.hse.logs.model

sealed interface FieldValue {
    data class Text(val value: String) : FieldValue
    data class Number(val value: Double) : FieldValue
    data class Logical(val value: Boolean) : FieldValue
    data object Null : FieldValue
}
