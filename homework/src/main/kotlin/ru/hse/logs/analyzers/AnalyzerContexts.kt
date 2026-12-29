package ru.hse.logs.analyzers

import ru.hse.logs.model.LogRecord

class RecordActionContext(
    record: LogRecord,
    private val state: AnalyzerRuntimeState
) {
    val R = RecordAccessor(record)

    fun print(vararg values: Any?) {
        state.print(*values)
    }

    fun countBy(counterName: String, key: String) {
        state.countBy(counterName, key)
    }
}

class LifecycleContext(
    private val state: AnalyzerRuntimeState
) {
    fun print(vararg values: Any?) {
        state.print(*values)
    }

    fun report(counterName: String) {
        state.report(counterName)
    }
}