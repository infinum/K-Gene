import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

class Line(val quantity: Int)

class Invoice(val lines: List<Line>)

fun allFilled(invoices: List<Invoice>): Boolean = invoices.all { invoice -> invoice.lines.any { line -> line.quantity > 0 } }

fun nonEmpty(values: List<Int>): List<Int> = values.filter {
    if (it == 0) return@filter false
    true
}

fun doubledEvens(values: List<Int>): List<Int> = values.filter {
    fun twice(x: Int) = x * 2
    class Holder(val value: Int)
    Holder(twice(it)).value % 4 == 0
}

private fun mutantOf(function: String, description: String) =
    lastMutants().single { it[3] == function && it[5] == description }[0].toInt()

private fun <T> under(id: Int, call: () -> T): T {
    KgeneState.active = id
    try {
        return call()
    } finally {
        KgeneState.active = -1
    }
}

fun box(): String {
    val invoices = listOf(Invoice(listOf(Line(0), Line(2))), Invoice(listOf(Line(1))))
    if (!allFilled(invoices)) return "Fail: allFilled without a mutant is false"
    val inner = mutantOf("allFilled", "any to none")
    if (under(inner) { allFilled(invoices) }) return "Fail: inner mutant $inner left allFilled true"
    val outer = mutantOf("allFilled", "all to none")
    if (under(outer) { allFilled(invoices) }) return "Fail: outer mutant $outer left allFilled true"

    if (nonEmpty(listOf(0, 1, 2)) != listOf(1, 2)) return "Fail: nonEmpty without a mutant is ${nonEmpty(listOf(0, 1, 2))}"
    val labelled = mutantOf("nonEmpty", "filter to filterNot")
    val labelledResult = under(labelled) { nonEmpty(listOf(0, 1, 2)) }
    if (labelledResult != listOf(0)) return "Fail: mutant $labelled made nonEmpty $labelledResult"

    if (doubledEvens(listOf(1, 2, 3, 4)) != listOf(2, 4)) return "Fail: doubledEvens without a mutant is ${doubledEvens(listOf(1, 2, 3, 4))}"
    val local = mutantOf("doubledEvens", "filter to filterNot")
    val localResult = under(local) { doubledEvens(listOf(1, 2, 3, 4)) }
    if (localResult != listOf(1, 3)) return "Fail: mutant $local made doubledEvens $localResult"
    return "OK"
}
