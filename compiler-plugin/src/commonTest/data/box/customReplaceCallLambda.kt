// KGENE_RULES: customReplaceCallLambda.properties
import com.infinum.kgene.compiler.lastManifest
import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

fun filterEager(values: Iterable<Int>, predicate: (Int) -> Boolean): List<Int> = values.toList().filter { !predicate(it) }

fun large(values: List<Int>): List<Int> = values.filter { it > 1 }

suspend fun limit(): Int = 1

suspend fun overLimit(values: List<Int>): List<Int> = values.filter { it > limit() }

fun positiveOrNothing(values: List<Int>): List<Int> = values.filter {
    if (it < 0) return emptyList()
    it > 0
}

fun <T> runSuspend(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
    return result!!.getOrThrow()
}

fun box(): String {
    val custom = lastMutants().filter { it[4] == "CUSTOM" }
    val plain = custom.singleOrNull { it[3] == "large" } ?: return "Fail: large has no CUSTOM mutant: $custom"
    if (custom.any { it[3] == "overLimit" || it[3] == "positiveOrNothing" }) return "Fail: a lambda that must stay inlined got a CUSTOM mutant: $custom"
    val skipped = lastManifest().filter { it.startsWith("#skipped=") }.map { it.removePrefix("#skipped=").split("\t")[2] }
    if (skipped.sorted() != listOf("overLimit", "positiveOrNothing")) return "Fail: skipped sites were $skipped"
    KgeneState.active = plain[0].toInt()
    val mutated = large(listOf(1, 2, 3))
    KgeneState.active = -1
    if (mutated != listOf(1)) return "Fail: CUSTOM mutant made large $mutated"
    if (large(listOf(1, 2, 3)) != listOf(2, 3)) return "Fail: large without a mutant is wrong"
    if (runSuspend { overLimit(listOf(1, 2)) } != listOf(2)) return "Fail: overLimit is wrong"
    if (positiveOrNothing(listOf(1, -1)) != emptyList<Int>()) return "Fail: positiveOrNothing is wrong"
    return "OK"
}
