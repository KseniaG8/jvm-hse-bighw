package ru.hse.logs.analyzers

typealias AnalyzerCondition = RecordContext.() -> Boolean
typealias AnalyzerAction = RecordActionContext.() -> Unit
typealias AnalyzerLifecycleAction = LifecycleContext.() -> Unit

data class AnalyzerRule(
    val eventName: String,
    val condition: AnalyzerCondition,
    val action: AnalyzerAction
)

data class AnalyzerModel(
    val name: String,
    val rules: List<AnalyzerRule>,
    val beginAction: AnalyzerLifecycleAction? = null,
    val endAction: AnalyzerLifecycleAction? = null,
    val variables: List<AnalyzerVariable<*>> = emptyList()
) {
    internal fun resetState() {
        variables.forEach { it.reset() }
    }
}