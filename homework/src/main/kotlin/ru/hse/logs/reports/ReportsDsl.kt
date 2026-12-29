package ru.hse.logs.reports

import kotlin.time.Duration

class ReportsBuilder {
    private val reports = mutableListOf<ReportConfig>()

    fun report(name: String, block: ReportBuilder.() -> Unit) {
        require(name.isNotBlank()) {
            "Имя отчёта не может быть пустым"
        }

        require(reports.none { it.name == name }) {
            "Отчёт с именем '$name' уже существует"
        }

        val builder = ReportBuilder(name)
        builder.block()
        reports += builder.build()
    }

    fun build(): ReportsConfig {
        return ReportsConfig(reports.toList())
    }
}

class ReportBuilder(
    private val name: String
) {
    private var analyzerSelection: NameSelection? = null
    private var variableSelection: NameSelection? = null
    private var counterSelection: NameSelection? = null
    private var trigger: ReportTrigger? = null
    private var destination: ReportDestination? = null

    fun analyzers(selection: Any) {
        check(analyzerSelection == null) {
            "Выбор анализаторов задан повторно в отчёте '$name'"
        }

        analyzerSelection = parseSelection(selection)
    }

    fun analyzers(vararg names: String) {
        check(analyzerSelection == null) {
            "Выбор анализаторов задан повторно в отчёте '$name'"
        }

        analyzerSelection = parseNames(names.toList())
    }

    fun variables(selection: Any) {
        check(variableSelection == null) {
            "Выбор переменных задан повторно в отчёте '$name'"
        }

        variableSelection = parseSelection(selection)
    }

    fun variables(vararg names: String) {
        check(variableSelection == null) {
            "Выбор переменных задан повторно в отчёте '$name'"
        }

        variableSelection = parseNames(names.toList())
    }

    fun counters(selection: Any) {
        check(counterSelection == null) {
            "Выбор счётчиков задан повторно в отчёте '$name'"
        }

        counterSelection = parseSelection(selection)
    }

    fun counters(vararg names: String) {
        check(counterSelection == null) {
            "Выбор счётчиков задан повторно в отчёте '$name'"
        }

        counterSelection = parseNames(names.toList())
    }

    fun every(duration: Duration) {
        check(trigger == null) {
            "Условие формирования отчёта '$name' задано повторно"
        }

        require(duration.isPositive()) {
            "Интервал отчёта '$name' должен быть положительным"
        }

        trigger = ReportTrigger.Every(duration)
    }

    fun afterEach(count: Int) {
        check(trigger == null) {
            "Условие формирования отчёта '$name' задано повторно"
        }

        require(count > 0) {
            "Количество записей для отчёта '$name' должно быть положительным"
        }

        trigger = ReportTrigger.AfterEach(count.toLong())
    }

    fun stdout() {
        setDestination(ReportDestination.Stdout)
    }

    fun stderr() {
        setDestination(ReportDestination.Stderr)
    }

    fun file(path: String) {
        require(path.isNotBlank()) {
            "Путь файла отчёта '$name' не может быть пустым"
        }

        setDestination(ReportDestination.File(path))
    }

    internal fun build(): ReportConfig {
        return ReportConfig(
            name = name,
            analyzers = requireNotNull(analyzerSelection) {
                "В отчёте '$name' не выбраны анализаторы"
            },
            variables = variableSelection,
            counters = counterSelection,
            trigger = requireNotNull(trigger) {
                "В отчёте '$name' не задано условие формирования"
            },
            destination = requireNotNull(destination) {
                "В отчёте '$name' не задан получатель"
            }
        )
    }

    private fun setDestination(value: ReportDestination) {
        check(destination == null) {
            "Получатель отчёта '$name' задан повторно"
        }

        destination = value
    }

    private fun parseSelection(value: Any): NameSelection {
        return if (value === ALL) {
            NameSelection.All
        } else {
            throw IllegalArgumentException(
                "Ожидался ALL или список имён в отчёте '$name'"
            )
        }
    }

    private fun parseNames(names: List<String>): NameSelection {
        require(names.isNotEmpty()) {
            "Список имён в отчёте '$name' не может быть пустым"
        }

        require(names.all { it.isNotBlank() }) {
            "Имена в отчёте '$name' не могут быть пустыми"
        }

        return NameSelection.Names(names.distinct())
    }
}

fun reports(block: ReportsBuilder.() -> Unit): ReportsConfig {
    return ReportsBuilder().apply(block).build()
}
