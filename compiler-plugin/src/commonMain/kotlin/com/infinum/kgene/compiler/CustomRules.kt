package com.infinum.kgene.compiler

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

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

@Serializable
private class RulesFileDto(val mutants: List<RuleDto>? = null)

@Serializable
private class RuleDto(
    val name: String? = null,
    val description: String? = null,
    val action: String? = null,
    val target: TargetDto = TargetDto(),
    val call: String? = null,
    val with: String? = null,
    val value: JsonPrimitive? = null,
    val from: JsonPrimitive? = null,
    val to: JsonPrimitive? = null,
)

@Serializable
private class TargetDto(
    val module: String? = null,
    val `package`: String? = null,
    val `class`: String? = null,
    val function: String? = null,
)

internal object CustomRules {
    private val json = Json { ignoreUnknownKeys = true }

    fun read(file: File): List<CustomRule> {
        val path = file.path
        if (!file.isFile) error("kgene: rules file $path does not exist")
        val root = try {
            json.decodeFromString<RulesFileDto>(file.readText())
        } catch (e: SerializationException) {
            error("kgene: invalid rules file $path: ${e.message}")
        }
        val entries = root.mutants ?: error("kgene: $path has no \"mutants\" array")
        return entries.mapIndexed(::toRule)
    }

    private fun toRule(index: Int, dto: RuleDto): CustomRule {
        val name = dto.name ?: error("kgene: mutants[$index] needs a \"name\"")
        val where = "kgene: mutant \"$name\""
        val actionName = dto.action ?: error("$where needs an \"action\": ${CustomAction.entries.joinToString { it.jsonName }}")
        val action = CustomAction.entries.firstOrNull { it.jsonName == actionName }
            ?: error("$where has unknown action \"$actionName\"; use one of ${CustomAction.entries.joinToString { it.jsonName }}")
        val rule = CustomRule(
            name = name,
            description = dto.description ?: "",
            action = action,
            module = dto.target.module?.let(::glob),
            packageName = dto.target.`package`?.let(::glob),
            className = dto.target.`class`?.let(::glob),
            functionName = dto.target.function?.let(::glob),
            call = dto.call?.let(::glob),
            with = dto.with,
            value = dto.value?.content,
            from = dto.from?.content,
            to = dto.to?.content,
        )
        val missing = when (action) {
            CustomAction.REMOVE_CALL -> listOf("call" to rule.call)
            CustomAction.REPLACE_CALL, CustomAction.WRAP_CALL -> listOf("call" to rule.call, "with" to rule.with)
            CustomAction.RETURN_VALUE -> listOf("value" to rule.value)
            CustomAction.WRAP_RETURN -> listOf("with" to rule.with)
            CustomAction.REPLACE_CONSTANT, CustomAction.REPLACE_ENUM -> listOf("from" to rule.from, "to" to rule.to)
        }.filter { it.second == null }.map { it.first }
        if (missing.isNotEmpty()) error("$where (${action.jsonName}) needs ${missing.joinToString { "\"$it\"" }}")
        return rule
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
