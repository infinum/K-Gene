// KGENE_RULES: customReplaceCall.properties
import com.infinum.kgene.compiler.lastMutants
import kotlin.math.max

fun biggest(a: Int, b: Int): Int = max(a, b)

fun box(): String {
    val rows = lastMutants().filter { it[1].endsWith("customReplaceCall.kt") && it[3] == "biggest" && it[4] == "CUSTOM" }
    val row = rows.singleOrNull() ?: return "Fail: expected one CUSTOM mutant in biggest: $rows"
    if (row.last() != "max becomes min") return "Fail: note column was '${row.last()}': $row"
    return "OK"
}
