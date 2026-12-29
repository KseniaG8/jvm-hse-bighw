package ru.hse.logs.analyzers

import ru.hse.logs.model.FieldValue

class AnalyzerRuntimeState(
    val analyzerName: String,
    private val output: (String) -> Unit = ::println
) {
    private val counters =
        mutableMapOf<String, MutableMap<String, Long>>()

    private val variables =
        mutableMapOf<String, () -> Any?>()

    var processedRecords: Long = 0L
        private set

    fun registerVariables(values: List<AnalyzerVariable<*>>) {
        variables.clear()

        values.forEach { variable ->
            variables[variable.name] = { variable.value }
        }
    }

    fun recordProcessed() {
        processedRecords++
    }

    fun print(vararg values: Any?) {
        val formattedValues = values.map(::formatValue)
        output((listOf(analyzerName) + formattedValues).joinToString("\t"))
    }

    fun countBy(counterName: String, key: String) {
        require(counterName.isNotBlank()) {
            "Имя счётчика не может быть пустым"
        }

        val counter = counters.getOrPut(counterName) {
            mutableMapOf()
        }

        counter[key] = (counter[key] ?: 0L) + 1L
    }

    fun report(counterName: String) {
        val counter = counters[counterName] ?: return

        counter.toSortedMap().forEach { (key, count) ->
            output(
                listOf(analyzerName, counterName, key, count)
                    .joinToString("\t")
            )
        }
    }

    fun countersSnapshot(): Map<String, Map<String, Long>> {
        return counters.mapValues { (_, values) ->
            values.toMap()
        }
    }

    fun snapshot(
        selectedVariables: Set<String>? = null,
        selectedCounters: Set<String>? = null
    ): AnalyzerSnapshot {
        val variableValues = variables
            .filterKeys {
                selectedVariables == null || it in selectedVariables
            }
            .mapValues { (_, getter) -> getter() }

        val counterValues = countersSnapshot()
            .filterKeys {
                selectedCounters == null || it in selectedCounters
            }

        return AnalyzerSnapshot(
            analyzerName = analyzerName,
            processedRecords = processedRecords,
            variables = variableValues,
            counters = counterValues
        )
    }

    private fun formatValue(value: Any?): String {
        return when (value) {
            null -> "null"
            FieldValue.Null -> "null"
            is FieldValue.Text -> value.value
            is FieldValue.Number -> value.value.toString()
            is FieldValue.Logical -> value.value.toString()
            else -> value.toString()
        }
    }
}