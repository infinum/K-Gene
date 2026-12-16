package com.infinum.kgene.compiler

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomRulesTest {
    private fun encode(vararg lines: String): String = Base64.getEncoder().encodeToString(lines.joinToString("\n").toByteArray(Charsets.UTF_8))

    @Test
    fun decodesRulesFromTheGradlePlugin() {
        val rules = CustomRules.decode(
            encode(
                "mutants=2",
                "0.name=remove audit",
                "0.action=removeCall",
                "0.call=com.acme.audit",
                "0.package=com.acme.**",
                "0.module=\\:core",
                "1.name=limit",
                "1.description=a\\nb",
                "1.action=replaceConstant",
                "1.from=100",
                "1.to=\\u010D",
                "1.class=Price|Order",
                "1.function=load*",
            ),
        )

        assertEquals(listOf(CustomAction.REMOVE_CALL, CustomAction.REPLACE_CONSTANT), rules.map { it.action })
        assertEquals("remove audit", rules[0].name)
        assertEquals("", rules[0].description)
        assertTrue(assertNotNull(rules[0].packageName).matches("com.acme.a.B"))
        assertTrue(assertNotNull(rules[0].call).matches("com.acme.audit"))
        assertTrue(assertNotNull(rules[0].module).matches(":core"))
        assertNull(rules[0].className)
        assertEquals("a\nb", rules[1].description)
        assertEquals("100" to "č", rules[1].from to rules[1].to)
        assertTrue(assertNotNull(rules[1].className).matches("Order"))
        assertTrue(assertNotNull(rules[1].functionName).matches("loadAll"))
    }

    @Test
    fun noRules() {
        assertEquals(emptyList(), CustomRules.decode(encode("mutants=0")))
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
}
