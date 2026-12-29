package ru.hse.logs

import ru.hse.logs.analyzers.AnalyzersConfig
import ru.hse.logs.reports.NameSelection
import ru.hse.logs.reports.ReportDestination
import ru.hse.logs.reports.ReportTrigger
import ru.hse.logs.reports.ReportsConfig
import ru.hse.logs.sources.FileSourceConfig
import ru.hse.logs.sources.SourcesConfig
import java.nio.file.Path

object ConfigurationValidator {

    fun validate(
        analyzers: AnalyzersConfig,
        sources: SourcesConfig,
        reports: ReportsConfig
    ) {
        validateAnalyzerNames(analyzers)
        validateSourceNames(sources)
        validateReportNames(reports)

        validateReportReferences(analyzers, reports)
        validateFilePathConflicts(sources, reports)
        validateReportTriggers(reports)
    }

    private fun validateAnalyzerNames(
        config: AnalyzersConfig
    ) {
        val names = config.analyzers.map { it.name }

        require(names.all { it.isNotBlank() }) {
            "Имена анализаторов не могут быть пустыми"
        }

        require(names.size == names.toSet().size) {
            "Имена анализаторов должны быть уникальными"
        }
    }

    private fun validateSourceNames(
        config: SourcesConfig
    ) {
        val names = config.sources.map { it.name }

        require(names.all { it.isNotBlank() }) {
            "Имена источников не могут быть пустыми"
        }

        require(names.size == names.toSet().size) {
            "Имена источников должны быть уникальными"
        }
    }

    private fun validateReportNames(
        config: ReportsConfig
    ) {
        val names = config.reports.map { it.name }

        require(names.all { it.isNotBlank() }) {
            "Имена отчётов не могут быть пустыми"
        }

        require(names.size == names.toSet().size) {
            "Имена отчётов должны быть уникальными"
        }
    }

    private fun validateReportReferences(
        analyzers: AnalyzersConfig,
        reports: ReportsConfig
    ) {
        val analyzersByName = analyzers.analyzers.associateBy { it.name }

        reports.reports.forEach { report ->
            val selectedAnalyzers = when (val selection = report.analyzers) {
                NameSelection.All -> analyzers.analyzers
                is NameSelection.Names -> {
                    require(selection.values.isNotEmpty()) {
                        "Отчёт '${report.name}': список анализаторов пуст"
                    }

                    selection.values.map { analyzerName ->
                        requireNotNull(analyzersByName[analyzerName]) {
                            "Отчёт '${report.name}': " +
                                    "анализатор '$analyzerName' не существует"
                        }
                    }
                }
            }

            when (val selection = report.variables) {
                null -> Unit

                NameSelection.All -> Unit

                is NameSelection.Names -> {
                    require(selection.values.isNotEmpty()) {
                        "Отчёт '${report.name}': список переменных пуст"
                    }

                    selectedAnalyzers.forEach { analyzer ->
                        val availableVariables =
                            analyzer.variables.map { it.name }.toSet()

                        selection.values.forEach { variableName ->
                            require(variableName in availableVariables) {
                                "Отчёт '${report.name}': " +
                                        "переменная '$variableName' " +
                                        "не существует в анализаторе '${analyzer.name}'"
                            }
                        }
                    }
                }
            }

            when (val selection = report.counters) {
                null -> Unit

                NameSelection.All -> Unit

                is NameSelection.Names -> {
                    require(selection.values.isNotEmpty()) {
                        "Отчёт '${report.name}': список счётчиков пуст"
                    }
                }
            }
        }
    }

    private fun validateFilePathConflicts(
        sources: SourcesConfig,
        reports: ReportsConfig
    ) {
        val inputPaths = sources.sources
            .filterIsInstance<FileSourceConfig>()
            .associate { source ->
                normalizePath(source.path) to source.name
            }

        reports.reports.forEach { report ->
            val destination = report.destination

            if (destination is ReportDestination.File) {
                val reportPath = normalizePath(destination.path)
                val sourceName = inputPaths[reportPath]

                require(sourceName == null) {
                    "Отчёт '${report.name}' записывает данные в файл, " +
                            "который используется источником '$sourceName': " +
                            destination.path
                }
            }
        }
    }

    private fun normalizePath(path: String): Path {
        require(path.isNotBlank()) {
            "Путь к файлу не может быть пустым"
        }

        return Path.of(path).toAbsolutePath().normalize()
    }

    private fun validateReportTriggers(
        config: ReportsConfig
    ) {
        config.reports.forEach { report ->
            when (val trigger = report.trigger) {
                is ReportTrigger.Every -> {
                    require(trigger.duration.isPositive()) {
                        "Отчёт '${report.name}': интервал every должен быть положительным"
                    }
                }

                is ReportTrigger.AfterEach -> {
                    require(trigger.count > 0) {
                        "Отчёт '${report.name}': afterEach должен быть положительным"
                    }
                }
            }
        }
    }
}
