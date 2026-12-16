package com.infinum.kgene.gradle

import java.io.StringReader
import java.util.Base64
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.gradle.api.GradleException

class CustomRulesFileTest {
    private val path = "/work/kgene-mutants.json"

    private fun decode(json: String): Properties =
        Properties().apply { load(StringReader(String(Base64.getDecoder().decode(CustomRulesFile.encode(json, path)), Charsets.UTF_8))) }

    private fun failure(json: String): String = assertFailsWith<GradleException> { CustomRulesFile.encode(json, path) }.message.orEmpty()

    @Test
    fun encodesAllSevenActions() {
        val rules = decode(
            """
            { "mutants": [
              { "name": "remove", "action": "removeCall", "call": "com.acme.audit", "target": { "package": "com.acme.**" } },
              { "name": "replace", "action": "replaceCall", "call": "kotlin.math.max", "with": "kotlin.math.min", "target": { "class": "Price" } },
              { "name": "wrap", "action": "wrapCall", "call": "com.acme.load", "with": "com.acme.orEmpty", "target": { "function": "load*" } },
              { "name": "value", "action": "returnValue", "value": "0", "target": { "module": "core" } },
              { "name": "wrapRet", "action": "wrapReturn", "with": "com.acme.negate" },
              { "name": "constant", "action": "replaceConstant", "from": "100", "to": "200", "description": "bump the limit" },
              { "name": "enum", "action": "replaceEnum", "from": "Color.RED", "to": "Color.BLUE" }
            ] }
            """.trimIndent(),
        )

        assertEquals("7", rules.getProperty("mutants"))
        assertEquals(
            listOf("removeCall", "replaceCall", "wrapCall", "returnValue", "wrapReturn", "replaceConstant", "replaceEnum"),
            (0..6).map { rules.getProperty("$it.action") },
        )
        assertEquals("com.acme.**", rules.getProperty("0.package"))
        assertEquals("Price", rules.getProperty("1.class"))
        assertEquals("load*", rules.getProperty("2.function"))
        assertEquals("core", rules.getProperty("3.module"))
        assertEquals("kotlin.math.min", rules.getProperty("1.with"))
        assertEquals("0", rules.getProperty("3.value"))
        assertEquals("bump the limit", rules.getProperty("5.description"))
        assertEquals("Color.RED" to "Color.BLUE", rules.getProperty("6.from") to rules.getProperty("6.to"))
        assertNull(rules.getProperty("4.call"))
    }

    @Test
    fun keepsJsonNumbersBooleansNullAndSpecialCharacters() {
        val rules = decode(
            """
            { "mutants": [
              { "name": "a=b, c\nd", "action": "returnValue", "value": null },
              { "name": "flag", "action": "returnValue", "value": true },
              { "name": "number", "action": "replaceConstant", "from": 100, "to": 1.5 },
              { "name": "quoted", "action": "returnValue", "value": "\"čšž\"" }
            ] }
            """.trimIndent(),
        )

        assertEquals("a=b, c\nd", rules.getProperty("0.name"))
        assertEquals("null", rules.getProperty("0.value"))
        assertEquals("true", rules.getProperty("1.value"))
        assertEquals("100" to "1.5", rules.getProperty("2.from") to rules.getProperty("2.to"))
        assertEquals("\"čšž\"", rules.getProperty("3.value"))
    }

    @Test
    fun encodingIsStable() {
        val json = """{ "mutants": [ { "name": "x", "action": "replaceConstant", "from": "1", "to": "2", "target": { "class": "A" } } ] }"""

        assertEquals(CustomRulesFile.encode(json, path), CustomRulesFile.encode(json, path))
    }

    @Test
    fun ignoresUnknownKeys() {
        val rules = decode("""{ "version": 2, "mutants": [ { "name": "x", "action": "wrapReturn", "with": "f", "extra": [1, 2] } ] }""")

        assertEquals("1", rules.getProperty("mutants"))
        assertEquals("f", rules.getProperty("0.with"))
    }

    @Test
    fun malformedJsonFailsWithFileName() {
        val message = failure("{ \"mutants\": [ { \"name\": \"broken\", \n  \"action\": } ] }")

        assertTrue(path in message, message)
        assertTrue(Regex("(line|offset|position|index)", RegexOption.IGNORE_CASE).containsMatchIn(message), message)
    }

    @Test
    fun missingMutantsArrayFails() {
        assertTrue("\"mutants\"" in failure("""{ "rules": [] }"""))
    }

    @Test
    fun missingNameFails() {
        assertTrue("mutants[0] needs a \"name\"" in failure("""{ "mutants": [ { "action": "wrapReturn", "with": "f" } ] }"""))
    }

    @Test
    fun missingFieldsFail() {
        val message = failure("""{ "mutants": [ { "name": "swap", "action": "replaceCall", "call": null } ] }""")

        assertTrue("swap" in message, message)
        assertTrue("\"call\", \"with\"" in message, message)
    }

    @Test
    fun unknownActionFails() {
        val message = failure("""{ "mutants": [ { "name": "odd", "action": "explode" } ] }""")

        assertTrue("odd" in message, message)
        assertTrue("explode" in message, message)
        listOf("removeCall", "replaceCall", "wrapCall", "returnValue", "wrapReturn", "replaceConstant", "replaceEnum")
            .forEach { assertTrue(it in message, "$it missing from: $message") }
    }
}
