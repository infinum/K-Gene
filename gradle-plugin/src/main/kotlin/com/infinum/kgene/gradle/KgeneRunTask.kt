package com.infinum.kgene.gradle

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Mutation runs depend on the whole test classpath and are meant to run on demand")
public abstract class KgeneRunTask : JavaExec() {
    @get:Internal
    public abstract val manifest: RegularFileProperty

    @get:OutputDirectory
    public abstract val reportDir: DirectoryProperty

    @get:Internal
    public abstract val rootDirectory: DirectoryProperty

    @get:Input
    public abstract val modulePath: Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    public abstract val testRoots: ConfigurableFileCollection

    @get:Input
    @get:Optional
    public abstract val classes: Property<String>

    @get:Input
    @get:Optional
    public abstract val operators: Property<String>

    @get:Input
    public abstract val timeoutFloor: Property<Long>

    @get:Input
    public abstract val fullMatrix: Property<Boolean>

    @get:Input
    public abstract val junitPlatformVersion: Property<String>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    override fun exec() {
        args = runnerArguments()
        val errorFile = reportDir.file(ERROR_FILE).get().asFile.apply { delete() }
        val stderr = StderrTail(errorOutput as? OutputStream ?: System.err)
        errorOutput = stderr
        logger.lifecycle("kgene: junit-platform ${junitPlatformVersion.get()}")
        try {
            super.exec()
        } catch (failure: RuntimeException) {
            errorSummary(stderr.text(), failure.message)?.let { summary ->
                errorFile.parentFile.mkdirs()
                errorFile.writeText(summary)
            }
            throw failure
        }
    }

    private fun runnerArguments(): List<String> = buildList {
        add("--manifest")
        add(manifest.get().asFile.absolutePath)
        add("--report-dir")
        add(reportDir.get().asFile.absolutePath)
        add("--project-dir")
        add(rootDirectory.get().asFile.absolutePath)
        add("--module")
        add(modulePath.get())
        add("--test-root")
        testRoots.files.forEach { add(it.absolutePath) }
        classes.orNull?.let { addAll(listOf("--classes", it)) }
        add("--timeout-floor")
        add(timeoutFloor.get().toString())
        operators.orNull?.let { addAll(listOf("--operators", it)) }
        if (fullMatrix.get()) add("--full-matrix")
    }
}

private const val STDERR_TAIL_BYTES = 64 * 1024

private class StderrTail(private val delegate: OutputStream) : OutputStream() {
    private val tail = ByteArrayOutputStream()

    override fun write(b: Int) {
        delegate.write(b)
        tail.write(b)
        trim()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        delegate.write(b, off, len)
        tail.write(b, off, len)
        trim()
    }

    override fun flush() = delegate.flush()

    fun text(): String = tail.toString(Charsets.UTF_8)

    private fun trim() {
        if (tail.size() <= STDERR_TAIL_BYTES * 2) return
        val kept = tail.toByteArray().let { it.copyOfRange(it.size - STDERR_TAIL_BYTES, it.size) }
        tail.reset()
        tail.write(kept)
    }
}
