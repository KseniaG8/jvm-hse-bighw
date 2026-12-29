package ru.hse.logs.reports

import ru.hse.logs.analyzers.AnalyzerRuntimeState
import ru.hse.logs.analyzers.AnalyzerSnapshot
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class ReportRuntime(
    private val config: ReportsConfig,
    private val output: (String) -> Unit
) {
    private var started = false

    private data class TimerKey(
        val reportName: String,
        val analyzerName: String
    )

    private val timerDeadlines = mutableMapOf<TimerKey, TimeMark>()

    fun start() {
        val filePaths = config.reports
            .mapNotNull { report ->
                (report.destination as? ReportDestination.File)?.path
            }
            .distinct()

        filePaths.forEach { filePath ->
            val path = Path.of(filePath)
            path.parent?.let(Files::createDirectories)

            Files.writeString(
                path,
                "",
                StandardCharsets.UTF_8,
                CREATE,
                TRUNCATE_EXISTING
            )
        }

        started = true
    }

    fun initialize(states: List<AnalyzerRuntimeState>) {
        timerDeadlines.clear()

        val initializedAt = TimeSource.Monotonic.markNow()

        config.reports.forEach { report ->
            val trigger = report.trigger as? ReportTrigger.Every
                ?: return@forEach

            states
                .filter { matchesAnalyzer(report, it.analyzerName) }
                .forEach { state ->
                    timerDeadlines[
                        TimerKey(report.name, state.analyzerName)
                    ] = initializedAt + trigger.duration
                }
        }
    }

    fun nextTimerDelay(): Duration? {
        return timerDeadlines.values
            .map { deadline -> deadline.elapsedNow().let { -it } }
            .minOrNull()
            ?.let { remaining ->
                if (remaining.isNegative()) Duration.ZERO else remaining
            }
    }


    fun onTimer(states: List<AnalyzerRuntimeState>) {
        config.reports.forEach reportLoop@{ report ->
            val trigger = report.trigger as? ReportTrigger.Every
                ?: return@reportLoop

            states.forEach stateLoop@{ state ->
                if (!matchesAnalyzer(report, state.analyzerName)) {
                    return@stateLoop
                }

                val key = TimerKey(report.name, state.analyzerName)
                val deadline = timerDeadlines[key]
                    ?: return@stateLoop

                if (!deadline.hasPassedNow()) {
                    return@stateLoop
                }

                val snapshot = createSnapshot(report, state)

                writeReport(
                    report,
                    formatReport(report, snapshot)
                )

                timerDeadlines[key] =
                    TimeSource.Monotonic.markNow() + trigger.duration
            }
        }
    }

    fun onRecordProcessed(state: AnalyzerRuntimeState) {
        if (!started) {
            start()
        }

        config.reports.forEach { report ->
            if (!matchesAnalyzer(report, state.analyzerName)) {
                return@forEach
            }

            val trigger = report.trigger as? ReportTrigger.AfterEach
                ?: return@forEach

            if (state.processedRecords % trigger.count != 0L) {
                return@forEach
            }

            val snapshot = createSnapshot(report, state)

            writeReport(
                report,
                formatReport(report, snapshot)
            )
        }
    }

    private fun createSnapshot(
        report: ReportConfig,
        state: AnalyzerRuntimeState
    ): AnalyzerSnapshot {
        val selectedVariables = when (val selection = report.variables) {
            null -> emptySet()
            NameSelection.All -> null
            is NameSelection.Names -> selection.values.toSet()
        }

        val selectedCounters = when (val selection = report.counters) {
            null -> emptySet()
            NameSelection.All -> null
            is NameSelection.Names -> selection.values.toSet()
        }

        return state.snapshot(
            selectedVariables = selectedVariables,
            selectedCounters = selectedCounters
        )
    }

    private fun writeReport(
        report: ReportConfig,
        content: String
    ) {
        when (val destination = report.destination) {
            ReportDestination.Stdout -> output(content)

            ReportDestination.Stderr -> System.err.println(content)

            is ReportDestination.File -> {
                Files.writeString(
                    Path.of(destination.path),
                    content + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    CREATE,
                    APPEND
                )
            }
        }
    }

    private fun matchesAnalyzer(
        report: ReportConfig,
        analyzerName: String
    ): Boolean {
        return when (val selection = report.analyzers) {
            NameSelection.All -> true
            is NameSelection.Names -> analyzerName in selection.values
        }
    }

    private fun formatReport(
        report: ReportConfig,
        snapshot: AnalyzerSnapshot
    ): String {
        return buildString {
            appendLine("Report: ${report.name}")
            appendLine("Analyzer: ${snapshot.analyzerName}")
            appendLine("Processed records: ${snapshot.processedRecords}")

            if (snapshot.variables.isNotEmpty()) {
                appendLine("Variables:")

                snapshot.variables.toSortedMap().forEach { (name, value) ->
                    appendLine("  $name = $value")
                }
            }

            if (snapshot.counters.isNotEmpty()) {
                appendLine("Counters:")

                snapshot.counters.toSortedMap().forEach { (counterName, values) ->
                    appendLine("  $counterName:")

                    values.toSortedMap().forEach { (key, count) ->
                        appendLine("    $key = $count")
                    }
                }
            }
        }.trimEnd()
    }
}
