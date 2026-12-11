// KGENE_EXCLUDE_FILES: .*/generated/.*

// FILE: generated/OrderMapper.kt
fun mappedTotal(amount: Int) = amount * 2

// FILE: invoice.kt
import com.infinum.kgene.compiler.lastMutants

fun invoiceTotal(amount: Int) = amount * 3

fun box(): String {
    val files = lastMutants().map { it[1].replace('\\', '/') }
    if (files.none { it.endsWith("invoice.kt") }) return "Fail: invoice.kt was not mutated: $files"
    if (files.any { it.endsWith("generated/OrderMapper.kt") }) return "Fail: a file matching excludeFiles was mutated: $files"
    return "OK"
}
