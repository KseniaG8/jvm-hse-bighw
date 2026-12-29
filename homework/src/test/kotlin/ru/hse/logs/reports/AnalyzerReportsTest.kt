package ru.hse.logs.reports

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import ru.hse.logs.analyzers.AnalyzerModel
import ru.hse.logs.analyzers.AnalyzerRule
import ru.hse.logs.analyzers.AnalyzerVariable
import ru.hse.logs.analyzers.AnalyzersConfig
import ru.hse.logs.analyzers.AnalyzerRunner
import ru.hse.logs.model.LogRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration.Companion.milliseconds

class AnalyzerReportsTest {

    @Test
    fun `afterEach creates report after every N records`() = runBlocking {
        val variable = AnalyzerVariable("seen", 0)

        val analyzer = AnalyzerModel(
            name = "errors",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {
                        variable.value++
                    }
                )
            ),
            variables = listOf(variable)
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "progress",
                    analyzers = NameSelection.All,
                    variables = NameSelection.All,
                    counters = null,
                    trigger = ReportTrigger.AfterEach(2),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports,
            reportOutput = reportOutput::add
        )

        val records = flowOf(
            LogRecord("test", 1, emptyMap()),
            LogRecord("test", 2, emptyMap()),
            LogRecord("test", 3, emptyMap()),
            LogRecord("test", 4, emptyMap()),
            LogRecord("test", 5, emptyMap())
        )

        runner.run(records)

        assertEquals(2, reportOutput.size)

        assertTrue(reportOutput[0].contains("Processed records: 2"))
        assertTrue(reportOutput[0].contains("seen = 2"))

        assertTrue(reportOutput[1].contains("Processed records: 4"))
        assertTrue(reportOutput[1].contains("seen = 4"))
    }

    @Test
    fun `report includes only selected analyzer variables and counters`() = runBlocking {
        val total = AnalyzerVariable("total", 0)
        val hidden = AnalyzerVariable("hidden", 0)

        val firstAnalyzer = AnalyzerModel(
            name = "first",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {
                        total.value++
                        hidden.value++
                        countBy("selected", "error")
                        countBy("ignored", "warning")
                    }
                )
            ),
            variables = listOf(total, hidden)
        )

        val secondAnalyzer = AnalyzerModel(
            name = "second",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {
                        print("second")
                    }
                )
            )
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "selected-data",
                    analyzers = NameSelection.Names(listOf("first")),
                    variables = NameSelection.Names(listOf("total")),
                    counters = NameSelection.Names(listOf("selected")),
                    trigger = ReportTrigger.AfterEach(1),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(
                listOf(firstAnalyzer, secondAnalyzer)
            ),
            reports = reports,
            reportOutput = reportOutput::add
        )

        runner.run(
            flowOf(LogRecord("test", 1, emptyMap()))
        )

        assertEquals(1, reportOutput.size)

        val report = reportOutput.single()

        assertTrue(report.contains("Analyzer: first"))
        assertTrue(report.contains("Processed records: 1"))

        assertTrue(report.contains("total = 1"))
        assertFalse(report.contains("hidden"))

        assertTrue(report.contains("selected:"))
        assertTrue(report.contains("error = 1"))

        assertFalse(report.contains("ignored"))
        assertFalse(report.contains("warning"))
        assertFalse(report.contains("Analyzer: second"))
    }

    @Test
    fun `report without variables and counters contains only processed count`() = runBlocking {
        val total = AnalyzerVariable("total", 0)

        val analyzer = AnalyzerModel(
            name = "counter",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {
                        total.value++
                        countBy("services", "billing")
                    }
                )
            ),
            variables = listOf(total)
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "simple",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.AfterEach(1),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports,
            reportOutput = reportOutput::add
        )

        runner.run(
            flowOf(
                LogRecord("test", 1, emptyMap()),
                LogRecord("test", 2, emptyMap())
            )
        )

        assertEquals(2, reportOutput.size)

        assertTrue(reportOutput[0].contains("Processed records: 1"))
        assertTrue(reportOutput[1].contains("Processed records: 2"))

        assertFalse(reportOutput[0].contains("Variables:"))
        assertFalse(reportOutput[0].contains("Counters:"))
    }


    @Test
    fun `stderr destination writes report to standard error`() = runBlocking {
        val analyzer = AnalyzerModel(
            name = "errors",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {}
                )
            )
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "stderr-report",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.AfterEach(1),
                    destination = ReportDestination.Stderr
                )
            )
        )

        val errorOutput = ByteArrayOutputStream()
        val originalError = System.err

        try {
            System.setErr(PrintStream(errorOutput))

            val runner = AnalyzerRunner(
                analyzers = AnalyzersConfig(listOf(analyzer)),
                reports = reports
            )

            runner.run(
                flowOf(LogRecord("test", 1, emptyMap()))
            )
        } finally {
            System.setErr(originalError)
        }

        val result = errorOutput.toString()

        assertTrue(result.contains("Report: stderr-report"))
        assertTrue(result.contains("Analyzer: errors"))
        assertTrue(result.contains("Processed records: 1"))
    }

    @Test
    fun `file destination writes report to file`() = runBlocking {
        val directory = Files.createTempDirectory("reports-test")
        val reportPath = directory.resolve("report.txt")

        val analyzer = AnalyzerModel(
            name = "errors",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {}
                )
            )
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "file-report",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.AfterEach(1),
                    destination = ReportDestination.File(reportPath.toString())
                )
            )
        )

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports
        )

        runner.run(
            flowOf(LogRecord("test", 1, emptyMap()))
        )

        val result = Files.readString(reportPath)

        assertTrue(result.contains("Report: file-report"))
        assertTrue(result.contains("Analyzer: errors"))
        assertTrue(result.contains("Processed records: 1"))
    }

    @Test
    fun `file destination clears file when input flow is empty`() = runBlocking {
        val directory = Files.createTempDirectory("reports-empty-test")
        val reportPath = directory.resolve("report.txt")

        Files.writeString(reportPath, "old report data")

        val analyzer = AnalyzerModel(
            name = "errors",
            rules = emptyList()
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "empty-report",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.AfterEach(1),
                    destination = ReportDestination.File(reportPath.toString())
                )
            )
        )

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports
        )

        runner.run(emptyFlow())

        assertEquals("", Files.readString(reportPath))
    }

    @Test
    fun `repeated runner execution clears previous report file`() = runBlocking {
        val directory = Files.createTempDirectory("reports-repeat-test")
        val reportPath = directory.resolve("report.txt")

        val analyzer = AnalyzerModel(
            name = "errors",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {}
                )
            )
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "repeat-report",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.AfterEach(1),
                    destination = ReportDestination.File(reportPath.toString())
                )
            )
        )

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports
        )

        runner.run(
            flowOf(LogRecord("first", 1, emptyMap()))
        )

        val firstResult = Files.readString(reportPath)
        assertTrue(firstResult.contains("Processed records: 1"))

        runner.run(
            flowOf(
                LogRecord("second", 1, emptyMap()),
                LogRecord("second", 2, emptyMap())
            )
        )

        val secondResult = Files.readString(reportPath)

        assertTrue(secondResult.contains("Processed records: 1"))
        assertTrue(secondResult.contains("Processed records: 2"))
        assertEquals(2, Regex("Report: repeat-report").findAll(secondResult).count())
    }

    @Test
    fun `every creates reports periodically while flow is active`() = runBlocking {
        val analyzer = AnalyzerModel(
            name = "errors",
            rules = emptyList()
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "periodic",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.Every(25.milliseconds),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports,
            reportOutput = reportOutput::add
        )

        val records = flow {
            emit(LogRecord("test", 1, emptyMap()))
            delay(150)
        }

        runner.run(records)

        assertTrue(reportOutput.size >= 2)

        reportOutput.forEach { report ->
            assertTrue(report.contains("Report: periodic"))
            assertTrue(report.contains("Analyzer: errors"))
            assertTrue(report.contains("Processed records: 1"))
        }
    }

    @Test
    fun `every does not accumulate missed timer events`() = runBlocking {
        val analyzer = AnalyzerModel(
            name = "slow",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {
                        Thread.sleep(80)
                    }
                )
            )
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "periodic",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.Every(20.milliseconds),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports,
            reportOutput = reportOutput::add
        )

        runner.run(
            flowOf(
                LogRecord("test", 1, emptyMap()),
                LogRecord("test", 2, emptyMap()),
                LogRecord("test", 3, emptyMap())
            )
        )

        assertTrue(reportOutput.isNotEmpty())
        assertTrue(reportOutput.size <= 4)
    }

    @Test
    fun `every does not create report when flow ends before first interval`() = runBlocking {
        val analyzer = AnalyzerModel(
            name = "errors",
            rules = emptyList()
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "periodic",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.Every(200.milliseconds),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports,
            reportOutput = reportOutput::add
        )

        runner.run(
            flowOf(LogRecord("test", 1, emptyMap()))
        )

        assertTrue(reportOutput.isEmpty())
    }

    @Test
    fun `every creates separate reports for selected analyzers`() = runBlocking {
        val firstAnalyzer = AnalyzerModel(
            name = "first",
            rules = emptyList()
        )

        val secondAnalyzer = AnalyzerModel(
            name = "second",
            rules = emptyList()
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "first-report",
                    analyzers = NameSelection.Names(listOf("first")),
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.Every(25.milliseconds),
                    destination = ReportDestination.Stdout
                ),
                ReportConfig(
                    name = "second-report",
                    analyzers = NameSelection.Names(listOf("second")),
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.Every(40.milliseconds),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(
                listOf(firstAnalyzer, secondAnalyzer)
            ),
            reports = reports,
            reportOutput = reportOutput::add
        )

        runner.run(
            flow {
                emit(LogRecord("test", 1, emptyMap()))
                delay(150)
            }
        )

        assertTrue(reportOutput.any { it.contains("Report: first-report") })
        assertTrue(reportOutput.any { it.contains("Report: second-report") })

        assertTrue(
            reportOutput
                .filter { it.contains("Report: first-report") }
                .all { it.contains("Analyzer: first") }
        )

        assertTrue(
            reportOutput
                .filter { it.contains("Report: second-report") }
                .all { it.contains("Analyzer: second") }
        )
    }

    @Test
    fun `every interval starts when analyzer is initialized`() = runBlocking {
        val analyzer = AnalyzerModel(
            name = "errors",
            rules = emptyList(),
            beginAction = {
                Thread.sleep(100)
            }
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "initialization-report",
                    analyzers = NameSelection.All,
                    variables = null,
                    counters = null,
                    trigger = ReportTrigger.Every(30.milliseconds),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports,
            reportOutput = reportOutput::add
        )

        runner.run(emptyFlow())

        assertEquals(1, reportOutput.size)
        assertTrue(reportOutput.single().contains("Processed records: 0"))
    }

    @Test
    fun `every report contains state after current record processing`() = runBlocking {
        val processed = AnalyzerVariable("processed", 0)

        val analyzer = AnalyzerModel(
            name = "slow",
            rules = listOf(
                AnalyzerRule(
                    eventName = "all",
                    condition = { true },
                    action = {
                        Thread.sleep(100)
                        processed.value++
                    }
                )
            ),
            variables = listOf(processed)
        )

        val reports = ReportsConfig(
            reports = listOf(
                ReportConfig(
                    name = "periodic",
                    analyzers = NameSelection.All,
                    variables = NameSelection.All,
                    counters = null,
                    trigger = ReportTrigger.Every(20.milliseconds),
                    destination = ReportDestination.Stdout
                )
            )
        )

        val reportOutput = mutableListOf<String>()

        val runner = AnalyzerRunner(
            analyzers = AnalyzersConfig(listOf(analyzer)),
            reports = reports,
            reportOutput = reportOutput::add
        )

        runner.run(
            flow {
                emit(LogRecord("test", 1, emptyMap()))
                delay(100)
            }
        )

        assertTrue(reportOutput.isNotEmpty())

        assertTrue(
            reportOutput.all { report ->
                report.contains("Processed records: 1") &&
                        report.contains("processed = 1")
            }
        )
    }
}