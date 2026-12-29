package ru.hse.logs.analyzers

class AnalyzerVariable<T>(
    val name: String,
    initialValue: T
) {
    private val initialValue = initialValue

    var value: T = initialValue

    internal fun reset() {
        value = initialValue
    }
}
