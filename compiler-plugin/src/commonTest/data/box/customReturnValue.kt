// KGENE_RULES: customReturnValue.properties
import com.infinum.kgene.compiler.lastMutants
import com.infinum.kgene.runtime.KgeneState

fun isReady(): Boolean = true

fun alreadyFalse(): Boolean = false

fun box(): String {
    val rows = lastMutants().filter { it[1].endsWith("customReturnValue.kt") && it[4] == "CUSTOM" }
    if (rows.any { it[3] == "alreadyFalse" }) return "Fail: a return already equal to the rule value was mutated: $rows"
    val row = rows.singleOrNull { it[3] == "isReady" } ?: return "Fail: expected one CUSTOM mutant in isReady: $rows"
    if (row.last() != "ready is always false") return "Fail: note column was '${row.last()}': $row"
    if (!isReady()) return "Fail: isReady is wrong without a mutant"
    KgeneState.active = row[0].toInt()
    val mutated = isReady()
    KgeneState.active = -1
    if (mutated) return "Fail: the returnValue mutant did not make isReady return false"
    if (!isReady()) return "Fail: isReady is still false after the mutant was deactivated"
    return "OK"
}
