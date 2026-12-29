package ru.hse.logs.analyzers

data class AnalyzerSnapshot(
    val analyzerName: String,
    val processedRecords: Long,
    val variables: Map<String, Any?>,
    val counters: Map<String, Map<String, Long>>
)