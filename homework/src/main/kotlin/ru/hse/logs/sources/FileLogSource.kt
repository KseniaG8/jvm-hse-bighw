package ru.hse.logs.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import ru.hse.logs.model.JsonParser
import ru.hse.logs.model.LogRecord
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Paths
import java.nio.file.StandardOpenOption

class FileLogSource(
    private val config: FileSourceConfig
) {
    fun records(): Flow<LogRecord> = flow {
        val path = Paths.get(config.path)
        val pendingLine = ByteArrayOutputStream()

        var position = 0L
        var lineNumber = 0L
        var recordNumber = 0L

        suspend fun processLine(bytes: ByteArray) {
            lineNumber++

            val line = String(bytes, StandardCharsets.UTF_8)
                .removeSuffix("\r")

            val record = try {
                val json = Json.parseToJsonElement(line)

                JsonParser.parseRecord(
                    element = json,
                    sourceName = config.name,
                    recordNumber = recordNumber + 1,
                    lineNumber = lineNumber
                )
            } catch (exception: Exception) {
                val message = "Источник '${config.name}', строка $lineNumber: " +
                        "некорректная запись: ${exception.message}"

                when (config.invalid) {
                    InvalidPolicy.FAIL -> throw IllegalArgumentException(
                        message,
                        exception
                    )

                    InvalidPolicy.SKIP -> {
                        System.err.println(message)
                        return
                    }
                }
            }

            recordNumber++
            emit(record)
        }

        while (true) {
            currentCoroutineContext().ensureActive()

            FileChannel.open(path, StandardOpenOption.READ).use { channel ->
                channel.position(position)

                val buffer = ByteBuffer.allocate(8192)

                while (true) {
                    currentCoroutineContext().ensureActive()

                    val bytesRead = channel.read(buffer)

                    if (bytesRead < 0) {
                        break
                    }

                    if (bytesRead == 0) {
                        continue
                    }

                    position += bytesRead
                    buffer.flip()

                    while (buffer.hasRemaining()) {
                        val byte = buffer.get()

                        if (byte == '\n'.code.toByte()) {
                            processLine(pendingLine.toByteArray())
                            pendingLine.reset()
                        } else {
                            pendingLine.write(byte.toInt())
                        }
                    }

                    buffer.clear()
                }
            }

            when (config.mode) {
                SourceMode.ONCE -> {
                    if (pendingLine.size() > 0) {
                        processLine(pendingLine.toByteArray())
                    }
                    break
                }

                SourceMode.FOLLOW -> {
                    delay(100)
                }
            }
        }
    }.flowOn(Dispatchers.IO)
}