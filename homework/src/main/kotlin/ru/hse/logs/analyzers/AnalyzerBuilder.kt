package ru.hse.logs.analyzers

class AnalyzerBuilder(
    private val name: String
) {
    private val rules = mutableListOf<AnalyzerRule>()
    private val beginActions = mutableListOf<AnalyzerLifecycleAction>()
    private val endActions = mutableListOf<AnalyzerLifecycleAction>()
    private val variables = mutableListOf<AnalyzerVariable<*>>()

    fun <T> variable(
        name: String,
        initialValue: T
    ): AnalyzerVariable<T> {
        require(name.isNotBlank()) {
            "Имя переменной не может быть пустым"
        }

        require(variables.none { it.name == name }) {
            "Переменная '$name' уже объявлена в анализаторе '${this.name}'"
        }

        val variable = AnalyzerVariable<T>(name, initialValue)

        require(
            initialValue is String ||
                    initialValue is Number ||
                    initialValue is Boolean
        ) {
            "Переменная '$name' должна иметь строковое, числовое или логическое значение"
        }

        variables += variable
        return variable
    }

    fun BEGIN(block: AnalyzerLifecycleAction) {
        beginActions += block
    }

    fun END(block: AnalyzerLifecycleAction) {
        endActions += block
    }

    fun on(
        eventName: String,
        condition: AnalyzerCondition = { true }
    ): RuleBuilder {
        require(eventName.isNotBlank()) {
            "Имя правила не может быть пустым"
        }

        return RuleBuilder(eventName, condition) { rule ->
            rules += rule
        }
    }

    fun build(): AnalyzerModel {
        require(name.isNotBlank()) {
            "Имя анализатора не может быть пустым"
        }

        val ruleNames = rules.map { it.eventName }
        require(ruleNames.size == ruleNames.toSet().size) {
            "Имена правил в анализаторе '$name' должны быть уникальными"
        }

        return AnalyzerModel(
            name = name,
            rules = rules.toList(),
            beginAction = if (beginActions.isEmpty()) null else {
                {
                    beginActions.forEach { action ->
                        action(this)
                    }
                }
            },
            endAction = if (endActions.isEmpty()) null else {
                {
                    endActions.forEach { action ->
                        action(this)
                    }
                }
            },
            variables = variables.toList()
        )
    }
}

class RuleBuilder(
    private val eventName: String,
    private val condition: AnalyzerCondition,
    private val onBuild: (AnalyzerRule) -> Unit
) {
    infix fun action(block: AnalyzerAction) {
        onBuild(
            AnalyzerRule(
                eventName = eventName,
                condition = condition,
                action = block
            )
        )
    }
}