package ru.hse.logs.analyzers

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import ru.hse.logs.ConfigurationValidator
import ru.hse.logs.model.LogRecord
import ru.hse.logs.reports.ReportRuntime
import ru.hse.logs.reports.ReportsConfig
import ru.hse.logs.sources.SourceConfig
import ru.hse.logs.sources.SourcesConfig
import ru.hse.logs.sources.records

class AnalyzerRunner(
    private val analyzers: AnalyzersConfig,
    private val sourceFlowFactory: (SourceConfig) -> Flow<LogRecord> = { it.records() },
    private val reports: ReportsConfig = ReportsConfig(emptyList()),
    reportOutput: ((String) -> Unit)? = null,
    private val output: (String) -> Unit = ::println
) {
    private val reportRuntime = ReportRuntime(
        reports,
        reportOutput ?: output
    )

    private data class WorkItem(
        val record: LogRecord,
        val completed: CompletableDeferred<Unit>
    )

    private data class AnalyzerExecution(
        val analyzer: AnalyzerModel,
        val state: AnalyzerRuntimeState
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun run(records: Flow<LogRecord>) {
        reportRuntime.start()

        val executions = createExecutions()
        val states = executions.map { it.state }

        reportRuntime.initialize(states)

        executions.forEach { execution ->
            try {
                execution.analyzer.beginAction?.invoke(
                    LifecycleContext(execution.state)
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                throw AnalyzerExecutionException(
                    analyzerName = execution.analyzer.name,
                    phase = "BEGIN",
                    cause = error
                )
            }
        }

        coroutineScope {
            val workerChannels = executions.map {
                Channel<WorkItem>(Channel.BUFFERED)
            }

            val workerJobs = executions.zip(workerChannels).map {
                    (execution, channel) ->
                launch {
                    processAnalyzerRecords(execution, channel)
                }
            }

            val sourceChannel = records
                .buffer(1)
                .produceIn(this)

            try {
                while (true) {
                    val delay = reportRuntime.nextTimerDelay()

                    val result: ChannelResult<LogRecord>? =
                        if (delay == null) {
                            sourceChannel.receiveCatching()
                        } else {
                            select {
                                onTimeout(
                                    delay.inWholeMilliseconds.coerceAtLeast(1)
                                ) {
                                    null
                                }

                                sourceChannel.onReceiveCatching { received ->
                                    received
                                }
                            }
                        }

                    if (result == null) {
                        reportRuntime.onTimer(states)
                        continue
                    }

                    if (result.isClosed) {
                        reportRuntime.onTimer(states)
                        break
                    }

                    val record = result.getOrThrow()

                    val completions = executions.map {
                        CompletableDeferred<Unit>()
                    }

                    workerChannels.zip(completions).forEach {
                            (channel, completed) ->
                        channel.send(
                            WorkItem(record, completed)
                        )
                    }

                    completions.forEach {
                        it.await()
                    }

                    executions.forEach { execution ->
                        reportRuntime.onRecordProcessed(execution.state)
                    }

                    reportRuntime.onTimer(states)
                }
            } finally {
                sourceChannel.cancel()

                workerChannels.forEach {
                    it.close()
                }

                workerJobs.forEach {
                    it.cancel()
                }
            }
        }

        executions.forEach { execution ->
            try {
                execution.analyzer.endAction?.invoke(
                    LifecycleContext(execution.state)
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                throw AnalyzerExecutionException(
                    analyzerName = execution.analyzer.name,
                    phase = "END",
                    cause = error
                )
            }
        }
    }

    suspend fun run(sources: SourcesConfig) {
        ConfigurationValidator.validate(
            analyzers,
            sources,
            reports
        )

        val records =
            if (sources.sources.isEmpty()) {
                emptyFlow()
            } else {
                merge(
                    *sources.sources
                        .map { sourceFlowFactory(it) }
                        .toTypedArray()
                )
            }

        run(records)
    }

    private fun createExecutions(): List<AnalyzerExecution> {
        return analyzers.analyzers.map { analyzer ->
            analyzer.resetState()

            val state = AnalyzerRuntimeState(
                analyzer.name,
                output
            )

            state.registerVariables(analyzer.variables)

            AnalyzerExecution(analyzer, state)
        }
    }

    private suspend fun processAnalyzerRecords(
        execution: AnalyzerExecution,
        channel: Channel<WorkItem>
    ) {
        for (item in channel) {
            try {
                execution.analyzer.rules.forEach { rule ->
                    val conditionMatches = try {
                        rule.condition(RecordContext(item.record))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        throw createRuleException(
                            execution,
                            rule,
                            item.record,
                            "condition",
                            error
                        )
                    }

                    if (conditionMatches) {
                        try {
                            rule.action(
                                RecordActionContext(
                                    item.record,
                                    execution.state
                                )
                            )
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            throw createRuleException(
                                execution,
                                rule,
                                item.record,
                                "action",
                                error
                            )
                        }
                    }
                }

                execution.state.recordProcessed()
                item.completed.complete(Unit)
            } catch (error: Throwable) {
                item.completed.completeExceptionally(error)
                throw error
            }
        }
    }

    private fun createRuleException(
        execution: AnalyzerExecution,
        rule: AnalyzerRule,
        record: LogRecord,
        phase: String,
        cause: Throwable
    ): AnalyzerExecutionException {
        return AnalyzerExecutionException(
            analyzerName = execution.analyzer.name,
            phase = phase,
            ruleName = rule.eventName,
            sourceName = record.sourceName,
            recordNumber = record.recordNumber,
            lineNumber = record.lineNumber,
            cause = cause
        )
    }
}
