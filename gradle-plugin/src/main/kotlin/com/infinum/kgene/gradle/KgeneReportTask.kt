package com.infinum.kgene.gradle

import java.io.File
import java.io.Serializable
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

internal data class ReportEntry(val path: String, val target: String?, val reportDir: File?, val skipReason: String?) : Serializable {
    private companion object {
        private const val serialVersionUID = 1L
    }
}

@DisableCachingByDefault(because = "The combined report reads the module reports written by this build")
internal abstract class KgeneReportTask : DefaultTask() {
    @get:Internal
    abstract val entries: ListProperty<ReportEntry>

    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun write() {
        val report = CombinedReport(entries.get().map(::result), rootDirectory.get().asFile, outputDir.get().asFile)
        report.write()
        logger.lifecycle(report.summaryLine())
    }

    private fun result(entry: ReportEntry): ModuleResult {
        val reportDir = entry.reportDir
        if (entry.skipReason != null || reportDir == null) {
            return ModuleResult(entry.path, entry.target, null, ModuleStatus.SKIPPED, null, entry.skipReason)
        }
        val json = File(reportDir, REPORT_JSON)
        if (!json.isFile) {
            val error = File(reportDir, ERROR_FILE).takeIf(File::isFile)?.readText()?.trim()?.takeIf(String::isNotEmpty)
            return ModuleResult(entry.path, entry.target, reportDir, ModuleStatus.FAILED, null, error ?: NO_REPORT)
        }
        return runCatching { readModuleCounts(json.readText()) }.fold(
            onSuccess = { ModuleResult(entry.path, entry.target, reportDir, ModuleStatus.COMPLETED, it) },
            onFailure = { ModuleResult(entry.path, entry.target, reportDir, ModuleStatus.FAILED, null, "unreadable report $json: ${it.message}") },
        )
    }
}

internal const val ERROR_FILE = "kgene-error.txt"
private const val NO_REPORT = "no report was written; the run did not finish or a task it needs failed"
