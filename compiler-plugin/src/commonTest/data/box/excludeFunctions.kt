// KGENE_EXCLUDE_FUNCTIONS: .*\.skipped
import com.infinum.kgene.compiler.lastMutants

class Price(val amount: Int) {
    fun doubled() = amount * 2

    fun skipped() = amount * 3

    override fun toString() = "Price(${amount + 1})"
}

fun box(): String {
    val functions = lastMutants().map { it[3] }
    if ("Price.doubled" !in functions) return "Fail: Price.doubled was not mutated: $functions"
    if ("Price.skipped" in functions) return "Fail: Price.skipped was mutated despite excludeFunctions: $functions"
    if ("Price.toString" in functions) return "Fail: Price.toString was mutated: $functions"
    return "OK"
}
