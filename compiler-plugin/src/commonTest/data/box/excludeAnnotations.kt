// KGENE_EXCLUDE_ANNOTATIONS: .*\.Generated

// FILE: androidx/compose/runtime/Composable.kt
package androidx.compose.runtime

annotation class Composable

// FILE: generated/Generated.kt
package generated

annotation class Generated

// FILE: screen.kt
import androidx.compose.runtime.Composable
import com.infinum.kgene.compiler.lastMutants
import generated.Generated

@Composable
fun total(amount: Int): Int = amount * 2

@Generated
fun mapped(amount: Int): Int = amount * 3

fun box(): String {
    val functions = lastMutants().map { it[3] }.toSet()
    if ("total" !in functions) return "Fail: setting excludeAnnotations did not replace the Composable default: $functions"
    if ("mapped" in functions) return "Fail: a function annotated with an excluded annotation was mutated: $functions"
    return "OK"
}
