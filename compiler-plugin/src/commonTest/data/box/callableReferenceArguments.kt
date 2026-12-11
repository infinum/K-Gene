import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

class Order(val id: Int, val paid: Boolean)

fun isPaid(order: Order) = order.paid

val orders = listOf(Order(1, true), Order(2, false), Order(3, true))

fun paidByProperty(): List<Int> = orders.filter(Order::paid).map { it.id }

fun paidByFunction(): List<Int> = orders.filter(::isPaid).map { it.id }

fun knownIds(ids: Set<Int>): List<Int> = listOf(1, 2, 4).filter(ids::contains)

fun builtIds(id: Int): List<Int> = listOf(1, 2, 4).filter(buildSet { add(id) }::contains)

private fun mutantOf(function: String) =
    lastMutants().single { it[3] == function && it[5] == "filter to filterNot" }[0].toInt()

private fun check(function: String, original: List<Int>, mutated: List<Int>, call: () -> List<Int>): String? {
    val id = mutantOf(function)
    KgeneState.active = -1
    val before = call()
    KgeneState.active = id
    val after = call()
    KgeneState.active = -1
    if (before != original) return "Fail: $function without a mutant is $before"
    if (after != mutated) return "Fail: mutant $id made $function $after"
    return null
}

fun box(): String {
    check("paidByProperty", listOf(1, 3), listOf(2)) { paidByProperty() }?.let { return it }
    check("paidByFunction", listOf(1, 3), listOf(2)) { paidByFunction() }?.let { return it }
    check("knownIds", listOf(1, 4), listOf(2)) { knownIds(setOf(1, 4)) }?.let { return it }
    check("builtIds", listOf(2), listOf(1, 4)) { builtIds(2) }?.let { return it }
    return "OK"
}
