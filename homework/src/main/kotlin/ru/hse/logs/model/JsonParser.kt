package ru.hse.logs.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

object JsonParser {

    fun parseRecord(
        element: JsonElement,
        sourceName: String,
        recordNumber: Long,
        lineNumber: Long? = null
    ): LogRecord {

        val jsonObject = element as? JsonObject
            ?: throw IllegalArgumentException(
                "Ожидался JSON-объект"
            )

        val fields = jsonObject.mapValues { (name, value) ->
            parseFieldValue(name, value)
        }

        return LogRecord(
            sourceName = sourceName,
            recordNumber = recordNumber,
            fields = fields,
            lineNumber = lineNumber
        )
    }

    private fun parseFieldValue(
        name: String,
        element: JsonElement
    ): FieldValue {

        return when (element) {
            JsonNull -> FieldValue.Null

            is JsonObject, is JsonArray ->
                throw IllegalArgumentException(
                    "Поле '$name' не должно содержать вложенный объект или массив"
                )

            is JsonPrimitive -> {
                when {
                    element.isString ->
                        FieldValue.Text(element.content)

                    element.booleanOrNull != null ->
                        FieldValue.Logical(element.booleanOrNull!!)

                    element.doubleOrNull != null ->
                        FieldValue.Number(element.doubleOrNull!!)

                    else ->
                        throw IllegalArgumentException(
                            "Не удалось определить тип поля '$name'"
                        )
                }
            }
        }
    }
}
