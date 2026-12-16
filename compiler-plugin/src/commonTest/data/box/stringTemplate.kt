// KGENE_RULES: stringTemplate.properties
import com.infinum.kgene.compiler.lastMutants

fun limit(): Int {
    val value = 100
    return value
}

fun label(x: Int): String = "$x ${100}"

fun box(): String {
    val rows = lastMutants().filter { it[1].endsWith("stringTemplate.kt") && it[4] == "CUSTOM" }
    if (rows.none { it[3] == "limit" && it[2] == "5" }) return "Fail: the rule did not mutate the constant outside the template: $rows"
    if (rows.any { it[2] == "9" }) return "Fail: the constant inside the string template was mutated: $rows"
    return "OK"
}
