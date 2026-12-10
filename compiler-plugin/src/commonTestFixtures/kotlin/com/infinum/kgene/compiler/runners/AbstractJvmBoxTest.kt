package com.infinum.kgene.compiler.runners

import com.infinum.kgene.compiler.configureTests
import org.jetbrains.kotlin.compiler.plugin.devkit.runners.DevKitJvmBoxTest

open class AbstractJvmBoxTest : DevKitJvmBoxTest({ configureTests() })
