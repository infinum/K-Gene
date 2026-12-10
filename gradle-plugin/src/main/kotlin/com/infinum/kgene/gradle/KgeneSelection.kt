package com.infinum.kgene.gradle

import org.gradle.api.GradleException

internal sealed interface KgeneSelection {
    fun includes(projectPath: String): Boolean

    data object None : KgeneSelection {
        override fun includes(projectPath: String): Boolean = false
    }

    data object All : KgeneSelection {
        override fun includes(projectPath: String): Boolean = true
    }

    data class Modules(val paths: Set<String>) : KgeneSelection {
        override fun includes(projectPath: String): Boolean = projectPath in paths
    }
}

internal fun selectedModules(value: String?): KgeneSelection {
    if (value == null) return KgeneSelection.None
    val paths = value.split(',').map(String::trim).filter(String::isNotEmpty).map { if (it.startsWith(':')) it else ":$it" }
    return if (paths.isEmpty()) KgeneSelection.All else KgeneSelection.Modules(paths.toSet())
}

private const val MODULE_ID_BITS = 20
private const val MAX_MODULE_INDEX = Int.MAX_VALUE shr MODULE_ID_BITS

internal fun mutantIdOffset(selectedPaths: Collection<String>, projectPath: String): Int {
    val index = selectedPaths.toSortedSet().indexOf(projectPath)
    check(index >= 0) { "$projectPath is not among the selected modules" }
    if (index > MAX_MODULE_INDEX) {
        throw GradleException(
            "K-Gene gives every mutated module its own range of mutant ids and fits at most ${MAX_MODULE_INDEX + 1} modules, " +
                "but $projectPath is module number ${index + 1}. Select fewer modules with -Pkgene=:a,:b.",
        )
    }
    return index shl MODULE_ID_BITS
}
