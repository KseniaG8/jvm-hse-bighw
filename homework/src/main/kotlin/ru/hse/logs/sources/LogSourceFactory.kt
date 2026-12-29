package ru.hse.logs.sources

import kotlinx.coroutines.flow.Flow
import ru.hse.logs.model.LogRecord

fun SourceConfig.records(): Flow<LogRecord> {
    return when (this) {
        is FileSourceConfig -> FileLogSource(this).records()
        is HttpSourceConfig -> HttpLogSource(this).records()
    }
}