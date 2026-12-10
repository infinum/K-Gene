package com.infinum.kgene.runner

import java.io.File

internal class Options(
    val manifest: File,
    val reportDir: File,
    val projectDir: File,
    val module: String,
    val testRoots: List<File>,
    val classPattern: String,
    val fullMatrix: Boolean,
    val timeoutFactor: Long,
    val timeoutFloorMillis: Long,
    val operators: Regex?,
)

internal fun parseOptions(args: Array<String>): Options {
    val values = mutableMapOf<String, MutableList<String>>()
    var key: String? = null
    args.forEach { arg ->
        if (arg.startsWith("--")) {
            key = arg.removePrefix("--")
            values.getOrPut(key!!) { mutableListOf() }
        } else {
            values.getValue(key!!).add(arg)
        }
    }
    fun one(name: String) = values[name]?.singleOrNull() ?: error("missing --$name")
    return Options(
        manifest = File(one("manifest")),
        reportDir = File(one("report-dir")),
        projectDir = File(one("project-dir")),
        module = values["module"]?.singleOrNull() ?: "",
        testRoots = values["test-root"].orEmpty().map(::File).filter(File::exists),
        classPattern = values["classes"]?.singleOrNull() ?: ".*",
        fullMatrix = "full-matrix" in values,
        timeoutFactor = values["timeout-factor"]?.singleOrNull()?.toLong() ?: 10,
        timeoutFloorMillis = values["timeout-floor"]?.singleOrNull()?.toLong() ?: 2_000,
        operators = values["operators"]?.singleOrNull()?.let { Regex(it) },
    )
}
