import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

class Catalog(private val minimum: Int) {
    suspend fun threshold(): Int = minimum

    suspend fun inStock(levels: List<Int>): List<Int> = levels.filter { it > threshold() }
}

fun positiveOrFail(values: List<Int>): List<Int> = values.filter {
    if (it == 0) return listOf(-1)
    it > 0
}

fun <T> runSuspend(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
    return result!!.getOrThrow()
}

private fun mutantOf(function: String, description: String) =
    lastMutants().single { it[3] == function && it[5] == description }[0].toInt()

fun box(): String {
    val catalog = Catalog(2)
    val stockSwap = mutantOf("Catalog.inStock", "filter to filterNot")
    KgeneState.active = -1
    val inStock = runSuspend { catalog.inStock(listOf(1, 2, 3, 4)) }
    KgeneState.active = stockSwap
    val outOfStock = runSuspend { catalog.inStock(listOf(1, 2, 3, 4)) }
    KgeneState.active = -1
    if (inStock != listOf(3, 4)) return "Fail: inStock without a mutant is $inStock"
    if (outOfStock != listOf(1, 2)) return "Fail: mutant $stockSwap made inStock $outOfStock"

    val positiveSwap = mutantOf("positiveOrFail", "filter to filterNot")
    val positive = positiveOrFail(listOf(-2, 3))
    val stopped = positiveOrFail(listOf(1, 0, 2))
    KgeneState.active = positiveSwap
    val negative = positiveOrFail(listOf(-2, 3))
    val stoppedMutated = positiveOrFail(listOf(1, 0, 2))
    KgeneState.active = -1
    if (positive != listOf(3) || stopped != listOf(-1)) return "Fail: positiveOrFail without a mutant is $positive, $stopped"
    if (negative != listOf(-2) || stoppedMutated != listOf(-1)) return "Fail: mutant $positiveSwap made positiveOrFail $negative, $stoppedMutated"
    return "OK"
}
