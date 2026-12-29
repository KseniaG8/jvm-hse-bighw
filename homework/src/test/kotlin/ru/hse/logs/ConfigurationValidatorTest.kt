package ru.hse.logs

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import ru.hse.logs.analyzers.AnalyzerBuilder
import ru.hse.logs.analyzers.AnalyzersConfig
import ru.hse.logs.analyzers.AnalyzerRunner
import ru.hse.logs.reports.ReportConfig
import ru.hse.logs.reports.ReportDestination
import ru.hse.logs.reports.ReportTrigger
import ru.hse.logs.reports.NameSelection
import ru.hse.logs.reports.ReportsConfig
import ru.hse.logs.sources.FileSourceConfig
import ru.hse.logs.sources.InvalidPolicy
import ru.hse.logs.sources.SourceMode
import ru.hse.logs.sources.SourcesConfig
import java.nio.file.Files

class ConfigurationValidatorTest {

    private fun analyzerConfig(): AnalyzersConfig {
        val analyzer = AnalyzerBuilder("main").apply {
            variable("total", 0)
        }.build()

        return AnalyzersConfig(listOf(analyzer))
    }

    private fun sourceConfig(path: String): SourcesConfig {
        return SourcesConfig(
            listOf(
                FileSourceConfig(
                    name = "input",
                    path = path,
                    mode = SourceMode.ONCE,
                    invalid = InvalidPolicy.FAIL
                )
            )
        )
    }

    private fun reportConfig(
        analyzers: NameSelection = NameSelection.All,
        variables: NameSelection? = null,
        destination: ReportDestination = ReportDestination.Stdout
    ): ReportsConfig {
        return ReportsConfig(
            listOf(
                ReportConfig(
                    name = "summary",
                    analyzers = analyzers,
                    variables = variables,
                    counters = null,
                    trigger = ReportTrigger.AfterEach(1),
                    destination = destination
                )
            )
        )
    }

    @Test
    fun `valid configuration is accepted`() {
        ConfigurationValidator.validate(
            analyzers = analyzerConfig(),
            sources = sourceConfig("input.json"),
            reports = reportConfig(
                variables = NameSelection.Names(listOf("total"))
            )
        )
    }

    @Test
    fun `unknown analyzer is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            ConfigurationValidator.validate(
                analyzers = analyzerConfig(),
                sources = sourceConfig("input.json"),
                reports = reportConfig(
                    analyzers = NameSelection.Names(listOf("unknown"))
                )
            )
        }
    }

    @Test
    fun `unknown variable is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            ConfigurationValidator.validate(
                analyzers = analyzerConfig(),
                sources = sourceConfig("input.json"),
                reports = reportConfig(
                    variables = NameSelection.Names(listOf("missing"))
                )
            )
        }
    }

    @Test
    fun `input and report paths cannot match`() {
        assertFailsWith<IllegalArgumentException> {
            ConfigurationValidator.validate(
                analyzers = analyzerConfig(),
                sources = sourceConfig("input.json"),
                reports = reportConfig(
                    destination = ReportDestination.File("input.json")
                )
            )
        }
    }

    @Test
    fun `different paths are accepted`() {
        ConfigurationValidator.validate(
            analyzers = analyzerConfig(),
            sources = sourceConfig("input.json"),
            reports = reportConfig(
                destination = ReportDestination.File("output.txt")
            )
        )
    }

    @Test
    fun `conflicting report path does not truncate input file`() {
        val inputFile = Files.createTempFile(
            "goodroad-input-",
            ".json"
        )

        try {
            val originalContent = """{"message":"important data"}"""
            Files.writeString(inputFile, originalContent)

            val runner = AnalyzerRunner(
                analyzers = analyzerConfig(),
                sourceFlowFactory = {
                    error("Источник не должен запускаться")
                },
                reports = reportConfig(
                    destination = ReportDestination.File(
                        inputFile.toString()
                    )
                )
            )

            runBlocking {
                try {
                    runner.run(sourceConfig(inputFile.toString()))
                    throw AssertionError(
                        "Ожидалась ошибка конфигурации"
                    )
                } catch (exception: IllegalArgumentException) {
                }
            }

            assertEquals(
                originalContent,
                Files.readString(inputFile)
            )
        } finally {
            Files.deleteIfExists(inputFile)
        }
    }
}
