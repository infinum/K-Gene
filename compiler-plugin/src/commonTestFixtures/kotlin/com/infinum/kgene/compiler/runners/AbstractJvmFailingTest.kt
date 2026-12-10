package com.infinum.kgene.compiler.runners

import com.infinum.kgene.compiler.configureTests
import java.io.File
import kotlin.test.assertTrue
import org.jetbrains.kotlin.compiler.plugin.devkit.runners.DevKitJvmBoxTest

open class AbstractJvmFailingTest : DevKitJvmBoxTest({ configureTests() }) {
    override fun runTest(filePath: String) {
        val expected = File(filePath).readLines().first { it.startsWith(EXPECTED_ERROR) }.removePrefix(EXPECTED_ERROR).trim()
        val failure = runCatching { super.runTest(filePath) }.exceptionOrNull()
        assertTrue(failure != null, "Compilation of $filePath was expected to fail")
        val messages = generateSequence(failure) { it.cause }.mapNotNull { it.message }.joinToString("\n")
        assertTrue(expected in messages, "Expected '$expected' in:\n$messages")
    }

    private companion object {
        const val EXPECTED_ERROR = "// EXPECTED_ERROR:"
    }
}
