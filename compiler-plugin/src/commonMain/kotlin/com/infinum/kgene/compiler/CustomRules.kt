package com.infinum.kgene.compiler

import java.io.StringReader
import java.util.Base64
import java.util.Properties

internal enum class CustomAction(val jsonName: String) {
    REMOVE_CALL("removeCall"),
    REPLACE_CALL("replaceCall"),
    WRAP_CALL("wrapCall"),
    RETURN_VALUE("returnValue"),
    WRAP_RETURN("wrapReturn"),
    REPLACE_CONSTANT("replaceConstant"),
    REPLACE_ENUM("replaceEnum"),
}

internal class CustomRule(
    val name: String,
    val description: String,
    val action: CustomAction,
    val module: Regex?,
    val packageName: Regex?,
    val className: Regex?,
    val functionName: Regex?,
    val call: Regex?,
    val with: String?,
    val value: String?,
    val from: String?,
    val to: String?,
) {
    var sites = 0
}

/**
 * Reads the rules the Gradle plugin passes in the `rulesData` option: Base64 of a `java.util.Properties` text with
 * `mutants=<count>` and `<index>.<field>` keys. The Gradle plugin parses and checks the JSON rules file, so the
 * compiler plugin needs no JSON library.
 */
internal object CustomRules {
    fun decode(data: String): List<CustomRule> {
        val properties = Properties().apply { load(StringReader(String(Base64.getDecoder().decode(data), Charsets.UTF_8))) }
        val count = properties.getProperty("mutants")?.toIntOrNull() ?: error("kgene: rulesData has no mutant count")
        return List(count) { index -> toRule(index) { field -> properties.getProperty("$index.$field") } }
    }

    private fun toRule(index: Int, field: (String) -> String?): CustomRule {
        val name = field("name") ?: error("kgene: mutants[$index] needs a \"name\"")
        val actionName = field("action")
        val action = CustomAction.entries.firstOrNull { it.jsonName == actionName }
            ?: error("kgene: mutant \"$name\" has unknown action \"$actionName\"")
        return CustomRule(
            name = name,
            description = field("description") ?: "",
            action = action,
            module = field("module")?.let(::glob),
            packageName = field("package")?.let(::glob),
            className = field("class")?.let(::glob),
            functionName = field("function")?.let(::glob),
            call = field("call")?.let(::glob),
            with = field("with"),
            value = field("value"),
            from = field("from"),
            to = field("to"),
        )
    }

    fun glob(pattern: String): Regex = Regex(
        buildString {
            var i = 0
            while (i < pattern.length) {
                val c = pattern[i]
                when {
                    c == '*' && pattern.getOrNull(i + 1) == '*' -> { append(".*"); i++ }
                    c == '*' -> append("[^.]*")
                    c == '?' -> append(".")
                    c == '|' -> append("|")
                    else -> append(Regex.escape(c.toString()))
                }
                i++
            }
        },
    )
}
