package com.infinum.kgene.compiler

import com.infinum.kgene.compiler.runners.AbstractJvmBoxTest
import com.infinum.kgene.compiler.runners.AbstractJvmFailingTest
import org.jetbrains.kotlin.compiler.plugin.devkit.generateDevKitTestsWithJUnit5

fun main() = generateDevKitTestsWithJUnit5 {
    testClass<AbstractJvmBoxTest> {
        model("box")
    }
    testClass<AbstractJvmFailingTest> {
        model("failing")
    }
}
