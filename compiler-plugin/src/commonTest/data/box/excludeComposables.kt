// FILE: androidx/compose/runtime/Composable.kt
package androidx.compose.runtime

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.TYPE)
annotation class Composable

// FILE: screen.kt
import androidx.compose.runtime.Composable
import com.infinum.kgene.compiler.lastMutants

@Composable
fun total(amount: Int): Int = listOf(amount).map { it * 2 }.sum()

val badge = @Composable { count: Int -> count + 1 }

fun label(count: Int): String = if (count > 9) "9+" else "$count"

fun box(): String {
    val functions = lastMutants().map { it[3] }.toSet()
    if ("label" !in functions) return "Fail: label was not mutated: $functions"
    if (functions.any { it == "total" || it.startsWith("badge") }) return "Fail: composable code was mutated: $functions"
    return "OK"
}
