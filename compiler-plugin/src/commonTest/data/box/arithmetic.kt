import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

fun add(a: Int, b: Int) = a + b

fun box(): String {
    val id = lastMutants().single { it[3] == "add" && it[4] == "MATH" }[0].toInt()
    KgeneState.active = -1
    val original = add(2, 3)
    KgeneState.active = id
    val mutated = add(2, 3)
    KgeneState.active = -1
    if (original != 5) return "Fail: add(2, 3) without a mutant is $original"
    if (mutated == 5) return "Fail: mutant $id left add(2, 3) at 5"
    return "OK"
}
