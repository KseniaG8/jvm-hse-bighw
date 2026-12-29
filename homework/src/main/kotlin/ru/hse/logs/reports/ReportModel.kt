package ru.hse.logs.reports

import kotlin.time.Duration

data object ALL

sealed interface NameSelection {
    data object All : NameSelection
    data class Names(val values: List<String>) : NameSelection
}

sealed interface ReportTrigger {
    data class Every(val duration: Duration) : ReportTrigger
    data class AfterEach(val count: Long) : ReportTrigger
}

sealed interface ReportDestination {
    data object Stdout : ReportDestination
    data object Stderr : ReportDestination
    data class File(val path: String) : ReportDestination
}

data class ReportConfig(
    val name: String,
    val analyzers: NameSelection,
    val variables: NameSelection?,
    val counters: NameSelection?,
    val trigger: ReportTrigger,
    val destination: ReportDestination
)

data class ReportsConfig(
    val reports: List<ReportConfig>
)
