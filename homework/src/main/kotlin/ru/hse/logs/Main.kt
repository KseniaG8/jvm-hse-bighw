package ru.hse.logs

import kotlinx.coroutines.runBlocking
import ru.hse.logs.analyzers.AnalyzerRunner
import ru.hse.logs.analyzers.AnalyzersConfig
import ru.hse.logs.analyzers.analyzers
import ru.hse.logs.reports.ReportsConfig
import ru.hse.logs.reports.reports
import ru.hse.logs.sources.FOLLOW
import ru.hse.logs.sources.ONCE
import ru.hse.logs.sources.SKIP
import ru.hse.logs.sources.SourcesConfig
import ru.hse.logs.sources.sources
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

private data class ApplicationOptions(
    val demo: String,
    val file: String?,
    val url: String?,
    val mode: String
)

fun main(args: Array<String>) {
    if (args.contentEquals(arrayOf("--help"))) {
        printHelp()
        return
    }

    try {
        val options = parseArguments(args)

        val analyzerConfig = createAnalyzers()
        val sourceConfig = createSources(options)
        val reportConfig = createReports()

        runBlocking {
            AnalyzerRunner(
                analyzers = analyzerConfig,
                reports = reportConfig
            ).run(sourceConfig)
        }
    } catch (e: Exception) {
        System.err.println("Ошибка: ${e.message}")
        exitProcess(1)
    }
}

private fun parseArguments(args: Array<String>): ApplicationOptions {
    var demo = System.getenv("LOG_DEMO") ?: "file"
    var file = System.getenv("LOG_FILE")
    var url = System.getenv("LOG_URL")
    var mode = System.getenv("LOG_MODE") ?: "once"

    var index = 0

    while (index < args.size) {
        when (val argument = args[index]) {
            "--demo" -> {
                index++
                require(index < args.size) {
                    "После --demo необходимо указать file или http"
                }
                demo = args[index]
            }

            "--file" -> {
                index++
                require(index < args.size) {
                    "После --file необходимо указать путь"
                }
                file = args[index]
            }

            "--url" -> {
                index++
                require(index < args.size) {
                    "После --url необходимо указать адрес"
                }
                url = args[index]
            }

            "--mode" -> {
                index++
                require(index < args.size) {
                    "После --mode необходимо указать once или follow"
                }
                mode = args[index]
            }

            else -> throw IllegalArgumentException(
                "Неизвестный аргумент: $argument"
            )
        }

        index++
    }

    require(demo == "file" || demo == "http") {
        "Неизвестная демонстрация '$demo'. Допустимые значения: file, http"
    }

    require(mode == "once" || mode == "follow") {
        "Неизвестный режим '$mode'. Допустимые значения: once, follow"
    }

    require(demo != "http" || mode == "once") {
        "Параметр --mode применяется только к файловому источнику"
    }

    return ApplicationOptions(
        demo = demo,
        file = file,
        url = url,
        mode = mode
    )
}

private fun createSources(options: ApplicationOptions): SourcesConfig {
    return when (options.demo) {
        "file" -> {
            val path = requireNotNull(options.file) {
                "Укажите путь через --file или переменную LOG_FILE"
            }

            sources {
                file("input") {
                    this.path = path
                    mode = if (options.mode == "follow") FOLLOW else ONCE
                    invalid = SKIP
                }
            }
        }

        "http" -> {
            val address = requireNotNull(options.url) {
                "Укажите адрес через --url или переменную LOG_URL"
            }

            sources {
                http("input") {
                    url = address
                    poll = 1.seconds
                    timeout = 10.seconds

                    retry {
                        attempts = 2
                        delay = 1.seconds
                    }

                    maxResponseBytes = 1_048_576
                    invalid = SKIP
                }
            }
        }

        else -> error("Неизвестный тип демонстрации")
    }
}

private fun createAnalyzers(): AnalyzersConfig {
    return analyzers {
        analyzer("records") {
            val total = variable("total", 0L)

            BEGIN {
                print("Анализатор records запущен")
            }

            on("all") action {
                total.value++
            }

            END {
                print("records: всего обработано записей:", total.value)
            }
        }

        analyzer("errors") {
            val total = variable("total", 0L)
            val errors = variable("errors", 0L)

            BEGIN {
                print("Анализатор errors запущен")
            }

            on("all") action {
                total.value++
            }

            on("error") {
                R.stringOrNull("level") == "ERROR"
            } action {
                errors.value++
            }

            END {
                print("errors: всего обработано записей:", total.value)
                print("errors: записей с уровнем ERROR:", errors.value)
            }
        }
    }
}

private fun createReports(): ReportsConfig {
    return reports {
        report("progress") {
            analyzers("records")
            variables("total")
            afterEach(100)
            stderr()
        }
    }
}

private fun printHelp() {
    println(
        """
        Потоковый анализатор логов

        Использование:
          ./gradlew :homework:run --args="--demo file --file logs.jsonl"
          ./gradlew :homework:run --args="--demo file --file logs.jsonl --mode follow"
          ./gradlew :homework:run --args="--demo http --url http://127.0.0.1:8080/logs"

        Аргументы:
          --demo file|http     Выбор демонстрационной конфигурации
          --file PATH          Путь к JSONL-файлу
          --url URL            Адрес HTTP-источника
          --mode once|follow   Режим файлового источника
          --help               Показать справку

        Переменные окружения:
          LOG_DEMO             Демонстрация по умолчанию: file
          LOG_FILE             Путь к файлу
          LOG_URL              Адрес HTTP-сервера
          LOG_MODE             Режим файла: once или follow

        HTTP-сервер:
          ./gradlew :log-server:run
        """.trimIndent()
    )
}
