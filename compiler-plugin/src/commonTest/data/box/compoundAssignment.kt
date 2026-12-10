import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

fun pages(items: Int, perPage: Int): Int {
    var pages = items / perPage
    if (items % perPage > 0) {
        pages += 1
    }
    return pages
}

fun discounted(price: Int): Int {
    var total = price
    total -= 3
    return total
}

fun previous(start: Int): Int {
    var current = start
    --current
    return current
}

fun nextOf(start: Int): Int {
    var current = start
    val next = ++current
    return next
}

private fun mutantOf(function: String, description: String) =
    lastMutants().single { it[3] == function && it[5] == description }[0].toInt()

private fun check(name: String, id: Int, original: Int, mutated: Int, call: () -> Int): String? {
    KgeneState.active = -1
    val before = call()
    KgeneState.active = id
    val after = call()
    KgeneState.active = -1
    if (before != original) return "Fail: $name without a mutant is $before"
    if (after != mutated) return "Fail: mutant $id made $name $after instead of $mutated"
    return null
}

fun box(): String {
    check("pages(5, 2)", mutantOf("pages", "plus to minus"), 3, 1) { pages(5, 2) }?.let { return it }
    check("discounted(10)", mutantOf("discounted", "minus to plus"), 7, 13) { discounted(10) }?.let { return it }
    check("previous(5)", mutantOf("previous", "dec to inc"), 4, 6) { previous(5) }?.let { return it }
    check("nextOf(5)", mutantOf("nextOf", "inc to dec"), 6, 4) { nextOf(5) }?.let { return it }
    return "OK"
}
