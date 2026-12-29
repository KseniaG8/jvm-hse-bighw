package ru.hse.logs.analyzers

data class AnalyzersConfig(
    val analyzers: List<AnalyzerModel>
)

class AnalyzersBuilder {
    private val analyzers = mutableListOf<AnalyzerModel>()

    fun analyzer(
        name: String,
        block: AnalyzerBuilder.() -> Unit
    ) {
        val builder = AnalyzerBuilder(name)
        builder.block()
        analyzers += builder.build()
    }

    fun build(): AnalyzersConfig {
        val names = analyzers.map { it.name }

        require(names.size == names.toSet().size) {
            "Имена анализаторов должны быть уникальными"
        }

        return AnalyzersConfig(analyzers.toList())
    }
}

fun analyzers(
    block: AnalyzersBuilder.() -> Unit
): AnalyzersConfig {
    return AnalyzersBuilder().apply(block).build()
}
