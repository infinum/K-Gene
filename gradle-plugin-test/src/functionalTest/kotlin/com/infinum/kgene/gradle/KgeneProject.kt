package com.infinum.kgene.gradle

import com.autonomousapps.kit.GradleProject
import com.autonomousapps.kit.Source
import com.autonomousapps.kit.gradle.Dependency
import com.autonomousapps.kit.gradle.Plugin
import java.io.File
import org.jetbrains.kotlin.compiler.plugin.devkit.test.AbstractDevKitGradleProject
import org.jetbrains.kotlin.compiler.plugin.devkit.test.KotlinPlugins
import org.jetbrains.kotlin.compiler.plugin.devkit.test.pluginUnderTestVersion
import org.jetbrains.kotlin.compiler.plugin.devkit.test.source as devKitSource

internal enum class TestFramework { JUNIT5, JUNIT4 }

internal open class KgeneProject(
    kotlinVersion: String? = null,
    multiplatform: Boolean = false,
    private val testFramework: TestFramework = TestFramework.JUNIT5,
    private val readOnlyConfigurationCache: Boolean = true,
    private val extraSources: List<Source> = emptyList(),
    private val extraBuildScript: String = "",
    private val jvmTargets: List<String> = listOf("jvm"),
) : AbstractDevKitGradleProject(kotlinVersion, multiplatform) {
    override val pluginUnderTest: Plugin
        get() = Plugin("com.infinum.kgene", pluginUnderTestVersion)

    override val extraGradleProperties: List<String>
        get() = super.extraGradleProperties.filter { readOnlyConfigurationCache || "configuration-cache.read-only" !in it }

    override fun multiplatformTargetsBlock(): String = buildString {
        appendLine("kotlin {")
        jvmTargets.forEach { target ->
            appendLine(if (target == "jvm") "  jvm()" else "  jvm(\"$target\")")
            appendLine("  sourceSets.named(\"${target}Test\") { dependencies { implementation(\"org.junit.jupiter:junit-jupiter:5.10.1\") } }")
        }
        appendLine("}")
        appendLine("tasks.withType<Test>().configureEach { useJUnitPlatform() }")
    }

    override fun StringBuilder.onBuildScript() {
        append(
            when {
                multiplatform -> ""
                testFramework == TestFramework.JUNIT4 -> JVM_JUNIT4
                else -> JVM_JUNIT5
            },
        )
        append(extraBuildScript)
    }

    override fun sources(): List<Source> = calculatorSources(multiplatform, testFramework, jvmTargets) + extraSources

    fun moduleProject(vararg paths: String): GradleProject = multiModuleProject {
        root {}
        paths.forEach { path -> subproject(path) { sources(calculatorSources(multiplatform, testFramework, jvmTargets)) } }
    }

    fun dependentModuleProject(): GradleProject = multiModuleProject {
        root {}
        subproject(":a") { sources(calculatorSources(multiplatform, testFramework, jvmTargets)) }
        subproject(":b") {
            sources(doublerSources())
            dependencies(Dependency.project("implementation", ":a"))
        }
    }

    fun failingModuleProject(): GradleProject = multiModuleProject {
        root {}
        subproject(":a") { sources(calculatorSources(multiplatform, testFramework, jvmTargets)) }
        subproject(":b") {
            sources(calculatorSources(multiplatform, TestFramework.JUNIT4, jvmTargets))
            plugins(KotlinPlugins.jvm(kotlinVersion), pluginUnderTest)
            dependencies(Dependency("testImplementation", "junit:junit:4.13.2"))
        }
        subproject(":c") { plugins(Plugin("java-library")) }
    }

    fun androidLibraryProject(buildScriptExtra: String = "", librarySources: List<Source> = emptyList()): GradleProject =
        newGradleProjectBuilder(GradleProject.DslKind.KOTLIN)
            .withRootProject {
                withBuildScript {
                    plugins(Plugin(ANDROID_LIBRARY_PLUGIN, ANDROID_GRADLE_PLUGIN_VERSION, false), Plugin(pluginUnderTest.id, pluginUnderTest.version, false))
                }
                withDevKitSettings()
            }
            .withSubproject(":lib") {
                sources.addAll(calculatorSources(multiplatform = false, TestFramework.JUNIT5, jvmTargets = emptyList()))
                sources.addAll(librarySources)
                withFile("src/main/AndroidManifest.xml", "<manifest />\n")
                withBuildScript {
                    plugins(Plugin(ANDROID_LIBRARY_PLUGIN), Plugin(pluginUnderTest.id))
                    withKotlin(ANDROID_LIBRARY + buildScriptExtra)
                }
            }
            .write()

    fun nonJvmModuleProject(): GradleProject = multiModuleProject {
        root {}
        subproject(":a") { sources(calculatorSources(multiplatform, testFramework, jvmTargets)) }
        subproject(":web") {
            plugins(Plugin("org.jetbrains.kotlin.multiplatform"), pluginUnderTest)
            buildScript { withKotlin("kotlin { js { nodejs() } }\n") }
        }
    }

    companion object {
        private const val ANDROID_LIBRARY_PLUGIN = "com.android.library"
        private const val ANDROID_GRADLE_PLUGIN_VERSION = "9.4.1"

        private val ANDROID_LIBRARY =
            """
            android {
              namespace = "test.lib"
              compileSdk = 37
              defaultConfig { minSdk = 24 }
            }
            dependencies {
              testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
              testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
            }
            tasks.withType<Test>().configureEach { useJUnitPlatform() }

            """.trimIndent()

        private val JVM_JUNIT5 =
            """
            dependencies {
              testImplementation("org.junit.jupiter:junit-jupiter:5.10.1")
              testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
            }
            tasks.test { useJUnitPlatform() }

            """.trimIndent()

        private val JVM_JUNIT4 =
            """
            dependencies { testImplementation("junit:junit:4.13.2") }

            """.trimIndent()

        fun doublerSources(): List<Source> =
            listOf(
                devKitSource(
                    """
                    class Doubler {
                        fun double(value: Int): Int = value * 2

                        fun isLarge(value: Int): Boolean = value > 100
                    }
                    """,
                ),
                devKitSource(
                    """
                    class CalculatorFromBTest {
                        @Test
                        fun addsThroughTheDependency() {
                            assertEquals(5, Calculator().add(2, 3))
                            assertEquals(true, Calculator().isPositive(3))
                            assertEquals(false, Calculator().isPositive(-3))
                        }
                    }
                    """,
                    sourceSet = "test",
                    imports = listOf("org.junit.jupiter.api.Test", "org.junit.jupiter.api.Assertions.assertEquals"),
                ),
            )

        fun calculatorSources(multiplatform: Boolean, testFramework: TestFramework, jvmTargets: List<String>): List<Source> {
            val (testImport, assertImport) =
                when (testFramework) {
                    TestFramework.JUNIT5 -> "org.junit.jupiter.api.Test" to "org.junit.jupiter.api.Assertions.assertEquals"
                    TestFramework.JUNIT4 -> "org.junit.Test" to "org.junit.Assert.assertEquals"
                }
            val testSourceSets = if (multiplatform) jvmTargets.map { "${it}Test" } else listOf("test")
            val calculator =
                devKitSource(
                    """
                    class Calculator {
                        fun add(a: Int, b: Int): Int = a + b

                        fun isPositive(value: Int): Boolean = value > 0
                    }
                    """,
                    sourceSet = if (multiplatform) "commonMain" else "main",
                )
            return listOf(calculator) + testSourceSets.map { testSourceSet ->
                devKitSource(
                    """
                    class CalculatorTest {
                        @Test
                        fun adds() {
                            assertEquals(5, Calculator().add(2, 3))
                        }

                        @Test
                        fun knowsPositiveNumbers() {
                            assertEquals(true, Calculator().isPositive(3))
                            assertEquals(false, Calculator().isPositive(-3))
                        }
                    }
                    """,
                    sourceSet = testSourceSet,
                    imports = listOf(testImport, assertImport),
                )
            }
        }
    }
}

internal fun File.calculatorClass(target: String? = null): File =
    resolve("build/classes/kotlin/${target?.let { "$it/" }.orEmpty()}main/test/Calculator.class")

internal fun File.callsKgeneCheck(): Boolean = readBytes().toString(Charsets.ISO_8859_1).contains("kgeneCheck")

internal fun File.kgeneManifestIds(): Set<Int> = kgeneManifestRows().map { it[0].toInt() }.toSet()

internal fun File.kgeneManifestRows(): List<List<String>> =
    resolve("build/kgene/mutants.tsv").readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { it.split('\t') }

internal fun File.kgeneReport(): File = resolve("build/kgene/report/kgene-report.json")

internal fun File.combinedReport(extension: String = "json"): File = resolve("build/kgene/combined/kgene-report.$extension")

internal fun File.reportedCounts(): Map<String, Int> =
    Regex("\"(KILLED|SURVIVED|NO_COVERAGE|TIMED_OUT)\":(\\d+)").findAll(kgeneReport().readText())
        .associate { it.groupValues[1] to it.groupValues[2].toInt() }

internal fun File.reportedOperators(): Set<String> =
    Regex("\"operator\":\"([A-Z_]+)\"").findAll(kgeneReport().readText()).map { it.groupValues[1] }.toSet()

internal val MUTANTS_PRESENT = Regex("\"mutants\":\\[\\{")
