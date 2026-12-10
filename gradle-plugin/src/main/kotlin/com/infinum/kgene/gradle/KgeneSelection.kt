package com.infinum.kgene.gradle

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
