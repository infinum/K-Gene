package com.infinum.kgene.compiler

import java.io.File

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

internal object CustomRules {
    fun read(path: String): List<CustomRule> {
        val file = File(path)
        if (!file.isFile) error("kgene: rules file $path does not exist")
        val root = Json.parse(file.readText()) as? Map<*, *> ?: error("kgene: $path must be a JSON object with a \"mutants\" array")
        val entries = root["mutants"] as? List<*> ?: error("kgene: $path has no \"mutants\" array")
        return entries.mapIndexed { index, entry -> parseRule(entry as? Map<*, *> ?: error("kgene: mutants[$index] is not an object"), index) }
    }

    private fun parseRule(json: Map<*, *>, index: Int): CustomRule {
        fun text(key: String, source: Map<*, *> = json) = source[key]?.toString()
        val name = text("name") ?: error("kgene: mutants[$index] needs a \"name\"")
        val where = "kgene: mutant \"$name\""
        val actionName = text("action") ?: error("$where needs an \"action\": ${CustomAction.entries.joinToString { it.jsonName }}")
        val action = CustomAction.entries.firstOrNull { it.jsonName == actionName }
            ?: error("$where has unknown action \"$actionName\"; use one of ${CustomAction.entries.joinToString { it.jsonName }}")
        val target = json["target"] as? Map<*, *> ?: emptyMap<Any, Any>()
        val rule = CustomRule(
            name = name,
            description = text("description") ?: "",
            action = action,
            module = text("module", target)?.let(::glob),
            packageName = text("package", target)?.let(::glob),
            className = text("class", target)?.let(::glob),
            functionName = text("function", target)?.let(::glob),
            call = text("call")?.let(::glob),
            with = text("with"),
            value = text("value"),
            from = text("from"),
            to = text("to"),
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

internal object Json {
    fun parse(text: String): Any? = Parser(text).run {
        val value = readValue()
        skipSpace()
        if (pos != text.length) fail("unexpected trailing content")
        value
    }

    private class Parser(val text: String) {
        var pos = 0

        fun fail(message: String): Nothing {
            val line = text.substring(0, pos.coerceAtMost(text.length)).count { it == '\n' } + 1
            error("kgene: invalid JSON in rules file at line $line: $message")
        }

        fun skipSpace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun readValue(): Any? {
            skipSpace()
            if (pos >= text.length) fail("unexpected end")
            return when (val c = text[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) readNumber() else fail("unexpected '$c'")
            }
        }

        fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, pos)) fail("expected $word")
            pos += word.length
            return value
        }

        fun readNumber(): Any {
            val start = pos
            while (pos < text.length && (text[pos].isDigit() || text[pos] in "+-.eE")) pos++
            return text.substring(start, pos)
        }

        fun readString(): String {
            pos++
            val out = StringBuilder()
            while (true) {
                if (pos >= text.length) fail("unterminated string")
                when (val c = text[pos++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        when (val e = text[pos++]) {
                            'n' -> out.append('\n')
                            't' -> out.append('\t')
                            'r' -> out.append('\r')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            'u' -> { out.append(text.substring(pos, pos + 4).toInt(16).toChar()); pos += 4 }
                            else -> out.append(e)
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        fun readArray(): List<Any?> {
            pos++
            val items = mutableListOf<Any?>()
            skipSpace()
            if (text.getOrNull(pos) == ']') { pos++; return items }
            while (true) {
                items += readValue()
                skipSpace()
                when (text.getOrNull(pos)) {
                    ',' -> pos++
                    ']' -> { pos++; return items }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        fun readObject(): Map<String, Any?> {
            pos++
            val map = linkedMapOf<String, Any?>()
            skipSpace()
            if (text.getOrNull(pos) == '}') { pos++; return map }
            while (true) {
                skipSpace()
                if (text.getOrNull(pos) != '"') fail("expected a key")
                val key = readString()
                skipSpace()
                if (text.getOrNull(pos) != ':') fail("expected ':'")
                pos++
                map[key] = readValue()
                skipSpace()
                when (text.getOrNull(pos)) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> fail("expected ',' or '}'")
                }
            }
        }
    }
}
