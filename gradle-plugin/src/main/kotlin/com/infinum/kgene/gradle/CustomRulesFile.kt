package com.infinum.kgene.gradle

import groovy.json.JsonException
import groovy.json.JsonSlurper
import java.io.StringWriter
import java.util.Base64
import java.util.Properties
import org.gradle.api.GradleException

/**
 * Reads the custom mutants JSON file in Gradle, where Groovy's JSON parser is always available, so the compiler plugin
 * needs no JSON library. The compiler plugin gets the rules as Base64 of a `java.util.Properties` text, which keeps
 * the plugin option free of commas and line breaks:
 *
 * ```
 * mutants=2
 * 0.name=...
 * 0.action=replaceCall
 * 0.package=com.acme.**
 * ```
 */
internal object CustomRulesFile {
    private val actions = mapOf(
        "removeCall" to listOf("call"),
        "replaceCall" to listOf("call", "with"),
        "wrapCall" to listOf("call", "with"),
        "returnValue" to listOf("value"),
        "wrapReturn" to listOf("with"),
        "replaceConstant" to listOf("from", "to"),
        "replaceEnum" to listOf("from", "to"),
    )
    private val textFields = listOf("name", "description", "action", "call", "with")
    private val valueFields = listOf("value", "from", "to")
    private val targetFields = listOf("module", "package", "class", "function")

    fun encode(json: String, path: String): String {
        val root = try {
            JsonSlurper().parseText(json)
        } catch (e: JsonException) {
            fail("invalid rules file $path: ${e.message?.trim()}")
        } catch (e: IllegalArgumentException) {
            fail("invalid rules file $path: ${e.message?.trim()}")
        }
        val entries = (root as? Map<*, *>)?.get("mutants") as? List<*> ?: fail("$path has no \"mutants\" array")
        val properties = Properties()
        properties["mutants"] = entries.size.toString()
        entries.forEachIndexed { index, entry ->
            val rule = entry as? Map<*, *> ?: fail("mutants[$index] in $path is not an object")
            check(index, rule)
            properties.putAll(flatten(index, rule))
        }
        // store() writes a date comment and keys in hash order: drop the comments and sort, so the option is stable.
        val text = StringWriter().also { properties.store(it, null) }.toString()
            .lineSequence().filterNot { it.startsWith("#") }.filter(String::isNotEmpty).sorted().joinToString("\n")
        return Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
    }

    private fun check(index: Int, entry: Map<*, *>) {
        val name = entry["name"] as? String ?: fail("mutants[$index] needs a \"name\"")
        val where = "mutant \"$name\""
        val actionName = entry["action"] as? String ?: fail("$where needs an \"action\": ${actions.keys.joinToString()}")
        val required = actions[actionName] ?: fail("$where has unknown action \"$actionName\"; use one of ${actions.keys.joinToString()}")
        // A JSON null is a value of its own for "value", "from" and "to" (returnValue null), but not for "call" or "with".
        val missing = required.filter { field -> if (field in valueFields) !entry.containsKey(field) else entry[field] !is String }
        if (missing.isNotEmpty()) fail("$where ($actionName) needs ${missing.joinToString { "\"$it\"" }}")
        if (entry["target"] != null && entry["target"] !is Map<*, *>) fail("$where has a \"target\" that is not an object")
    }

    private fun flatten(index: Int, entry: Map<*, *>): Map<String, String> = buildMap {
        textFields.forEach { field -> (entry[field] as? String)?.let { put("$index.$field", it) } }
        valueFields.filter(entry::containsKey).forEach { field -> put("$index.$field", entry[field].toString()) }
        val target = entry["target"] as? Map<*, *> ?: emptyMap<Any, Any>()
        targetFields.forEach { field -> (target[field] as? String)?.let { put("$index.$field", it) } }
    }

    private fun fail(message: String): Nothing = throw GradleException("kgene: $message")
}
