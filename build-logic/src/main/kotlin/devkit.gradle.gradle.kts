import com.infinum.kgene.build.config
import com.infinum.kgene.build.kgeneCoordinates
import com.infinum.kgene.build.substituteKgeneArtifacts
import com.infinum.kgene.build.targetJvm17

plugins {
    kotlin("compiler.plugin.devkit.gradle-plugin")
}

pluginDevKit {
    config()
    compilerPlugin(kgeneCoordinates("kgene-compiler-plugin"))
}

targetJvm17()
substituteKgeneArtifacts()
