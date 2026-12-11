package com.infinum.kgene.gradle

import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.Variant
import com.infinum.kgene.BuildConfig
import com.infinum.kgene.PluginInfo
import java.io.File
import java.util.concurrent.Callable
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.FileCollection
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Delete
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.compiler.plugin.devkit.DevKitSupportPlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinBasePlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinTargetsContainer
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption
import org.jetbrains.kotlin.tooling.core.KotlinToolingVersion

public class KgeneSupportPlugin : DevKitSupportPlugin(PluginInfo.PLUGIN_INFO) {
    private lateinit var settings: KgeneSettings

    override fun apply(target: Project): Unit = with(target) {
        val extension = extensions.create(EXTENSION_NAME, KgeneExtension::class.java).apply {
            fullMatrix.convention(false)
            mutateGenerated.convention(false)
            androidVariant.convention(DEFAULT_ANDROID_VARIANT)
            timeoutFloor.convention(DEFAULT_TIMEOUT_FLOOR_MILLIS)
            rules.convention(layout.projectDirectory.file("kgene-mutants.json"))
            customSources.convention(layout.projectDirectory.dir("src/kgene/kotlin"))
        }
        if (!isSelected()) return
        plugins.withType(KotlinBasePlugin::class.java).configureEach { requireSupportedKotlin(it.pluginVersion) }
        settings = KgeneSettings(this, extension, mutantIdOffset(selectedModulePaths(), path))
        registerCombinedReport()
        pluginManager.withPlugin(KOTLIN_JVM_PLUGIN) {
            configureMutatedTarget(extensions.getByType(KotlinJvmExtension::class.java).target, settings, RUN_TASK_NAME)
        }
        pluginManager.withPlugin(KOTLIN_MULTIPLATFORM_PLUGIN) {
            afterEvaluate { configureMultiplatformTargets(settings) }
        }
        ANDROID_PLUGINS.forEach { androidPlugin ->
            pluginManager.withPlugin(androidPlugin) { configureAndroidTarget(settings) }
        }
    }

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean =
        kotlinCompilation.project.isSelected() && kotlinCompilation.isMutated(settings)

    override fun Project.applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> =
        settings.compilerOptions(kotlinCompilation.target)
}

private const val EXTENSION_NAME = "kgene"
private const val KOTLIN_EXTENSION = "kotlin"
private const val KOTLIN_JVM_PLUGIN = "org.jetbrains.kotlin.jvm"
private const val KOTLIN_MULTIPLATFORM_PLUGIN = "org.jetbrains.kotlin.multiplatform"
private val ANDROID_PLUGINS = listOf("com.android.library", "com.android.application")
private const val DEFAULT_ANDROID_VARIANT = "debug"
private const val ANDROID_UNIT_TEST_SUFFIX = "UnitTest"
private const val RUN_TASK_NAME = "kgeneRun"
private const val REPORT_TASK_NAME = "kgeneReport"
private const val RESET_TASK_NAME = "kgeneReportReset"
private const val REPORT_DIR_EXTRA = "kgeneReportDir"
private const val TARGET_EXTRA = "kgeneTarget"
private const val RUNNER_MAIN_CLASS = "com.infinum.kgene.runner.MainKt"
private const val RUNNER_MAX_HEAP = "3g"
private const val DEFAULT_TIMEOUT_FLOOR_MILLIS = 2_000L
private const val FALLBACK_JUNIT_PLATFORM_VERSION = "1.10.1"
private const val JUNIT_PLATFORM_GROUP = "org.junit.platform"

private fun Project.selection(): KgeneSelection = selectedModules(providers.gradleProperty("kgene").orNull)

private fun Project.isSelected(): Boolean = selection().includes(path)

private fun Project.selectedModulePaths(): Collection<String> =
    when (val selection = selection()) {
        is KgeneSelection.Modules -> selection.paths
        else -> rootProject.allprojects.map(Project::getPath)
    }

private fun Project.registerCombinedReport() {
    val root = rootProject
    if (REPORT_TASK_NAME in root.tasks.names) return
    val reset = root.tasks.register(RESET_TASK_NAME, Delete::class.java) { task ->
        task.description = "Deletes the K-Gene module reports that this build writes again, so the combined report only reads fresh ones."
    }
    val report = root.tasks.register(REPORT_TASK_NAME, KgeneReportTask::class.java) { task ->
        task.group = "verification"
        task.description = "Combines the K-Gene reports of every module mutated in this build."
        task.rootDirectory.set(root.layout.projectDirectory)
        task.outputDir.set(root.layout.buildDirectory.dir("kgene/combined"))
    }
    val selection = selection()
    gradle.taskGraph.whenReady { graph ->
        val reportTask = report.get()
        if (!graph.hasTask(reportTask)) return@whenReady
        val runs = graph.allTasks.mapNotNull(Task::reportEntry)
        val ran = runs.mapTo(mutableSetOf(), ReportEntry::path)
        val skipped = root.selectedModulePaths(selection).filterNot(ran::contains).map { ReportEntry(it, null, null, root.skipReason(it)) }
        reportTask.entries.set(runs + skipped)
        reset.get().delete(runs.flatMap { listOf(File(it.reportDir, REPORT_JSON), File(it.reportDir, ERROR_FILE)) })
    }
}

private fun Task.reportEntry(): ReportEntry? {
    val extra = extensions.extraProperties
    if (!extra.has(REPORT_DIR_EXTRA)) return null
    val reportDir = (extra.get(REPORT_DIR_EXTRA) as Provider<*>).get() as File
    return ReportEntry(project.path, (extra.get(TARGET_EXTRA) as String).ifEmpty { null }, reportDir, null)
}

private fun Project.selectedModulePaths(selection: KgeneSelection): List<String> =
    when (selection) {
        is KgeneSelection.Modules -> selection.paths.toList()
        KgeneSelection.All -> allprojects.filter { it.extensions.findByName(EXTENSION_NAME) != null }.map(Project::getPath)
        KgeneSelection.None -> emptyList()
    }

private fun Project.skipReason(modulePath: String): String {
    val module = findProject(modulePath) ?: return "no such project"
    return when {
        module.extensions.findByName(EXTENSION_NAME) == null -> "does not apply K-Gene"
        module.tasks.names.none { it.startsWith(RUN_TASK_NAME) } -> "no JVM target"
        else -> "not run in this build"
    }
}

private fun requireSupportedKotlin(kotlinVersion: String) {
    if (KotlinToolingVersion(kotlinVersion) < KotlinToolingVersion(BuildConfig.MINIMUM_KOTLIN_VERSION)) {
        throw GradleException(
            "K-Gene needs Kotlin ${BuildConfig.MINIMUM_KOTLIN_VERSION} or newer, but this build uses Kotlin $kotlinVersion.",
        )
    }
}

private fun Project.mutatedTargets(): List<KotlinTarget> =
    when (val kotlin = extensions.findByName(KOTLIN_EXTENSION)) {
        is KotlinJvmExtension -> listOf(kotlin.target)
        is KotlinTargetsContainer -> kotlin.targets.filter { it.platformType == KotlinPlatformType.jvm }
        else -> emptyList()
    }

private fun Project.configureMultiplatformTargets(settings: KgeneSettings) {
    val targets = mutatedTargets()
    settings.multipleTargets.set(targets.size > 1)
    if (targets.size == 1) {
        configureMutatedTarget(targets.single(), settings, RUN_TASK_NAME)
        return
    }
    val perTarget = targets.map { configureMutatedTarget(it, settings, RUN_TASK_NAME + it.name.replaceFirstChar(Char::uppercaseChar)) }
    if (perTarget.isNotEmpty()) {
        tasks.register(RUN_TASK_NAME) { task ->
            task.group = "verification"
            task.description = "Runs K-Gene mutation testing against the tests of every JVM target."
            task.dependsOn(perTarget)
        }
    }
}

private fun KotlinCompilation<*>.isMutated(settings: KgeneSettings): Boolean =
    when (target.platformType) {
        KotlinPlatformType.jvm -> name == KotlinCompilation.MAIN_COMPILATION_NAME
        KotlinPlatformType.androidJvm -> name == settings.androidVariant.get()
        else -> false
    }

private fun Project.configureMutatedTarget(target: KotlinTarget, settings: KgeneSettings, taskName: String): TaskProvider<KgeneRunTask> {
    val main = target.compilations.getByName(KotlinCompilation.MAIN_COMPILATION_NAME)
    val test = target.compilations.getByName(KotlinCompilation.TEST_COMPILATION_NAME)
    main.defaultSourceSet.kotlin.srcDir(settings.customSources.map { dir -> listOfNotNull(dir.asFile.takeIf(File::isDirectory)) })
    val tests = MutatedTests(
        classpath = files(mutatedClassesShadowedByTests(main, test), test.output.allOutputs, test.runtimeDependencyFiles),
        classesDirs = test.output.classesDirs,
        runtimeConfigurationName = checkNotNull(test.runtimeDependencyConfigurationName),
    )
    return configureMutatedCompilation(target, main, tests, settings, taskName)
}

private fun Project.configureAndroidTarget(settings: KgeneSettings) {
    val target = (extensions.findByName(KOTLIN_EXTENSION) as? KotlinAndroidExtension)?.target ?: return
    val androidComponents = androidComponents()
    androidComponents.onVariants(androidComponents.selector().all()) { variant ->
        val customSources = settings.customSources.get().asFile
        if (variant.name == settings.androidVariant.get() && customSources.isDirectory) {
            variant.sources.kotlin?.addStaticSourceDirectory(customSources.absolutePath)
        }
    }
    target.compilations.configureEach { main ->
        if (!main.isMutated(settings)) return@configureEach
        val unitTestTask = provider { tasks.getByName(main.name.unitTestTaskName()) as Test }
        val tests = MutatedTests(
            classpath = files(unitTestTask.map(Test::getClasspath)),
            classesDirs = files(unitTestTask.map(Test::getTestClassesDirs)),
            runtimeConfigurationName = main.name + ANDROID_UNIT_TEST_SUFFIX + "RuntimeClasspath",
        )
        configureMutatedCompilation(target, main, tests, settings, RUN_TASK_NAME)
    }
}

@Suppress("UNCHECKED_CAST")
private fun Project.androidComponents(): AndroidComponentsExtension<*, *, Variant> =
    extensions.getByType(AndroidComponentsExtension::class.java) as AndroidComponentsExtension<*, *, Variant>

private fun String.unitTestTaskName(): String = "test" + replaceFirstChar(Char::uppercaseChar) + ANDROID_UNIT_TEST_SUFFIX

private class MutatedTests(val classpath: FileCollection, val classesDirs: FileCollection, val runtimeConfigurationName: String)

private fun Project.configureMutatedCompilation(
    target: KotlinTarget,
    main: KotlinCompilation<*>,
    tests: MutatedTests,
    settings: KgeneSettings,
    taskName: String,
): TaskProvider<KgeneRunTask> {
    main.compileTaskProvider.configure { task ->
        task.outputs.upToDateWhen { false }
        task.outputs.doNotCacheIf("K-Gene writes the mutant manifest while compiling") { true }
        task.inputs.files(settings.rules).withPropertyName("kgeneRules").withPathSensitivity(PathSensitivity.NONE)
    }
    val junitPlatformVersion = configurations.named(tests.runtimeConfigurationName)
        .flatMap { it.incoming.resolutionResult.rootComponent }
        .map { it.junitPlatformEngineVersion() ?: FALLBACK_JUNIT_PLATFORM_VERSION }
    val projectDependencies = dependencies
    val runner = configurations.detachedConfiguration(projectDependencies.create(BuildConfig.RUNNER_COORDINATES))
        .apply { isTransitive = false }
    val launcher = configurations.detachedConfiguration().apply {
        dependencies.addLater(
            junitPlatformVersion.map { projectDependencies.create("$JUNIT_PLATFORM_GROUP:junit-platform-launcher:$it") },
        )
    }
    return tasks.register(taskName, KgeneRunTask::class.java) { task ->
        task.group = "verification"
        task.description = "Runs K-Gene mutation testing against the tests of the ${target.name.ifEmpty { "jvm" }} target."
        task.mainClass.set(RUNNER_MAIN_CLASS)
        task.maxHeapSize = RUNNER_MAX_HEAP
        task.classpath = files(runner, tests.classpath, launcher)
        task.manifest.set(settings.manifest(target))
        task.reportDir.set(settings.reportDir(target))
        task.rootDirectory.set(isolated.rootProject.projectDirectory)
        task.modulePath.set(path)
        task.testRoots.from(tests.classesDirs)
        task.classes.set(settings.classes)
        task.operators.set(settings.operators)
        task.timeoutFloor.set(settings.timeoutFloor)
        task.fullMatrix.set(settings.fullMatrix)
        task.junitPlatformVersion.set(junitPlatformVersion)
        task.dependsOn(":$RESET_TASK_NAME")
        task.finalizedBy(":$REPORT_TASK_NAME")
        task.extensions.extraProperties.set(REPORT_DIR_EXTRA, settings.reportDir(target).map { it.asFile })
        task.extensions.extraProperties.set(TARGET_EXTRA, if (taskName == RUN_TASK_NAME) "" else target.name)
    }
}

private fun Project.mutatedClassesShadowedByTests(main: KotlinCompilation<*>, test: KotlinCompilation<*>): FileCollection =
    files(
        Callable { if (test.recompilesSourcesOf(main)) main.output.classesDirs else emptyList<File>() },
    )

private fun KotlinCompilation<*>.recompilesSourcesOf(main: KotlinCompilation<*>): Boolean {
    if (main.allKotlinSourceSets.any { it in allKotlinSourceSets }) return true
    val mainDirectories = main.allKotlinSourceSets.flatMap { it.kotlin.srcDirs }.mapTo(mutableSetOf(), File::normalized)
    return allKotlinSourceSets.any { sourceSet -> sourceSet.kotlin.srcDirs.any { it.normalized() in mainDirectories } }
}

private fun File.normalized(): File = absoluteFile.normalize()

private fun ResolvedComponentResult.junitPlatformEngineVersion(): String? {
    val visited = mutableSetOf<ResolvedComponentResult>()
    val pending = ArrayDeque(listOf(this))
    while (pending.isNotEmpty()) {
        val component = pending.removeFirst()
        if (!visited.add(component)) continue
        val module = component.moduleVersion
        if (module?.group == JUNIT_PLATFORM_GROUP && module.name == "junit-platform-engine") return module.version
        component.dependencies.filterIsInstance<ResolvedDependencyResult>().mapTo(pending) { it.selected }
    }
    return null
}
