import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

fun isAdult(age: Int): Boolean = age >= 18

fun box(): String {
    val id = lastMutants().single { it[3] == "isAdult" && it[4] == "RETURN_VALUE" }[0].toInt()
    KgeneState.active = id
    val adult = isAdult(20)
    val child = isAdult(10)
    KgeneState.active = -1
    if (adult) return "Fail: return mutant $id left isAdult(20) true"
    if (!child) return "Fail: return mutant $id left isAdult(10) false"
    if (!isAdult(20) || isAdult(10)) return "Fail: isAdult without a mutant is wrong"
    return "OK"
}
