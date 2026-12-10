package com.infinum.kgene.compiler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CustomRulesTest {
    private fun rulesFile(content: String): File =
        File.createTempFile("rules", ".json").apply {
            deleteOnExit()
            writeText(content)
        }

    @Test
    fun parsesAllSevenActions() {
        val file = rulesFile(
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

        val rules = CustomRules.read(file)

        assertEquals(
            listOf(
                CustomAction.REMOVE_CALL,
                CustomAction.REPLACE_CALL,
                CustomAction.WRAP_CALL,
                CustomAction.RETURN_VALUE,
                CustomAction.WRAP_RETURN,
                CustomAction.REPLACE_CONSTANT,
                CustomAction.REPLACE_ENUM,
            ),
            rules.map { it.action },
        )
        assertTrue(assertNotNull(rules[0].packageName).matches("com.acme.a.B"))
        assertFalse(assertNotNull(rules[0].packageName).matches("org.acme.B"))
        assertTrue(assertNotNull(rules[1].className).matches("Price"))
        assertTrue(assertNotNull(rules[2].functionName).matches("loadAll"))
        assertTrue(assertNotNull(rules[3].module).matches("core"))
        assertEquals("kotlin.math.min", rules[1].with)
        assertEquals("0", rules[3].value)
        assertEquals("bump the limit", rules[5].description)
        assertEquals("Color.RED" to "Color.BLUE", rules[6].from to rules[6].to)
    }

    @Test
    fun globMatching() {
        assertTrue(CustomRules.glob("com.acme.**").matches("com.acme.a.B"))
        assertFalse(CustomRules.glob("com.acme.*").matches("com.acme.a.B"))
        assertTrue(CustomRules.glob("com.acme.*").matches("com.acme.B"))
        val alternatives = CustomRules.glob("Price|Order")
        assertTrue(alternatives.matches("Price"))
        assertTrue(alternatives.matches("Order"))
        assertFalse(alternatives.matches("Cart"))
    }

    @Test
    fun malformedJsonFailsWithFileName() {
        val file = rulesFile("{ \"mutants\": [ { \"name\": \"broken\", \n  \"action\": } ] }")

        val message = assertFailsWith<IllegalStateException> { CustomRules.read(file) }.message.orEmpty()

        assertTrue(file.path in message, message)
        assertTrue(Regex("(line|offset|position|index) ?\\d+|at path|Unexpected", RegexOption.IGNORE_CASE).containsMatchIn(message), message)
    }

    @Test
    fun unknownActionFails() {
        val file = rulesFile("""{ "mutants": [ { "name": "odd", "action": "explode" } ] }""")

        val message = assertFailsWith<IllegalStateException> { CustomRules.read(file) }.message.orEmpty()

        assertTrue("odd" in message, message)
        assertTrue("explode" in message, message)
        CustomAction.entries.forEach { assertTrue(it.jsonName in message, "${it.jsonName} missing from: $message") }
    }
}
