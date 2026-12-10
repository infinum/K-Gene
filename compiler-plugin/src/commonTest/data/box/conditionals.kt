import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

fun isPositive(x: Int): Boolean {
    if (x > 0) {
        return true
    }
    return false
}

fun box(): String {
    val id = lastMutants().single { it[3] == "isPositive" && it[5] == "> to >=" }[0].toInt()
    KgeneState.active = -1
    val original = isPositive(0)
    KgeneState.active = id
    val mutated = isPositive(0)
    KgeneState.active = -1
    if (original) return "Fail: isPositive(0) without a mutant is true"
    if (!mutated) return "Fail: boundary mutant $id left isPositive(0) false"
    return "OK"
}
