import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

interface Orders<T> {
    suspend fun forEach(action: suspend (T) -> Unit)
}

class OrderList<T>(private val items: List<T>) : Orders<T> {
    override suspend fun forEach(action: suspend (T) -> Unit) {
        for (item in items) action(item)
    }
}

inline fun <T> Orders<T>.filter(crossinline predicate: suspend (T) -> Boolean): Orders<T> = object : Orders<T> {
    override suspend fun forEach(action: suspend (T) -> Unit) = this@filter.forEach { if (predicate(it)) action(it) }
}

inline fun <T> Orders<T>.filterNot(crossinline predicate: suspend (T) -> Boolean): Orders<T> = object : Orders<T> {
    override suspend fun forEach(action: suspend (T) -> Unit) = this@filterNot.forEach { if (!predicate(it)) action(it) }
}

class Shipping(private val minimum: Int) {
    fun heavy(orders: Orders<Pair<String, Int>>): Orders<Pair<String, Int>> =
        orders.filter { (_, weight) -> weight > minimum }
}

fun <T> runSuspend(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
    return result!!.getOrThrow()
}

fun names(orders: Orders<Pair<String, Int>>): List<String> = runSuspend {
    val names = mutableListOf<String>()
    orders.forEach { names += it.first }
    names
}

fun box(): String {
    val orders = OrderList(listOf("light" to 1, "heavy" to 5))
    val swap = lastMutants().single { it[3] == "Shipping.heavy" && it[5] == "filter to filterNot" }[0].toInt()
    KgeneState.active = -1
    val original = names(Shipping(2).heavy(orders))
    KgeneState.active = swap
    val mutated = names(Shipping(2).heavy(orders))
    KgeneState.active = -1
    if (original != listOf("heavy")) return "Fail: heavy without a mutant is $original"
    if (mutated != listOf("light")) return "Fail: mutant $swap made heavy $mutated"
    return "OK"
}
