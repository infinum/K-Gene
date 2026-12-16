// EXPECTED_ERROR: no function kotlin.math.abs taking 2 parameter(s). Found: [abs(Double), abs(Float), abs(Int), abs(Long)]
// KGENE_RULES: missingReplacementFunction.properties
import kotlin.math.max

fun biggest(a: Int, b: Int): Int = max(a, b)

fun box(): String = "OK"
