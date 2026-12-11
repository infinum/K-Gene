import com.infinum.kgene.compiler.lastManifest
import com.infinum.kgene.compiler.lastMutants

class Item(val sizes: List<List<List<List<Int>>>>)

fun deep(items: List<Item>): Boolean = items.all { item ->
    item.sizes.any { boxes ->
        boxes.all { shelf ->
            shelf.any { row ->
                row.filter { it > 0 }.any { size -> size > 2 && size < 9 && size != 5 } && row.none { it < 0 }
            }
        }
    }
}

fun shallow(items: List<Int>): Boolean = items.all { it > 0 }

fun box(): String {
    val skipped = lastManifest().filter { it.startsWith("#skipped=") }.map { it.removePrefix("#skipped=").split("\t") }
    val deepSkips = skipped.filter { it[2] == "deep" }
    if (deepSkips.isEmpty()) return "Fail: nothing in deep was skipped: $skipped"
    if (deepSkips.any { "over the limit" !in it[3] }) return "Fail: unexpected skip reason: $deepSkips"
    if (skipped.any { it[2] == "shallow" }) return "Fail: shallow was skipped: $skipped"
    if (lastMutants().none { it[3] == "deep" && it[4] == "SWAP_FUNCTION" }) return "Fail: the inner calls of deep lost their mutants"
    if (lastMutants().none { it[3] == "shallow" && it[4] == "SWAP_FUNCTION" }) return "Fail: shallow lost its mutant"
    val items = listOf(Item(listOf(listOf(listOf(listOf(3))))))
    if (!deep(items)) return "Fail: deep without a mutant is false"
    return "OK"
}
