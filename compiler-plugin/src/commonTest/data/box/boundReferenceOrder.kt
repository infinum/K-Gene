import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

val evaluated = mutableListOf<String>()

fun <T> log(name: String, value: T): T {
    evaluated += name
    return value
}

inline fun countIn(accepts: (Int) -> Boolean, from: Int, to: Int): Int = (from until to).count(accepts)

fun evens(): Int = countIn(log("set", setOf(2, 4))::contains, log("from", 1), log("to", 5))

fun box(): String {
    val swap = lastMutants().single { it[3] == "evens" && it[4] == "SWAP_ARGUMENTS" }[0].toInt()
    KgeneState.active = -1
    evaluated.clear()
    val original = evens()
    if (original != 2) return "Fail: evens without a mutant is $original"
    if (evaluated != listOf("set", "from", "to")) return "Fail: arguments evaluated as $evaluated"
    KgeneState.active = swap
    evaluated.clear()
    val mutated = evens()
    KgeneState.active = -1
    if (mutated != 0) return "Fail: mutant $swap made evens $mutated"
    if (evaluated != listOf("set", "from", "to")) return "Fail: arguments under mutant $swap evaluated as $evaluated"
    return "OK"
}
