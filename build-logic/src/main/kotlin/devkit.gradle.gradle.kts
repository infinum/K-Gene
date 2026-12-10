import com.infinum.kgene.build.config

plugins {
    kotlin("compiler.plugin.devkit.gradle-plugin")
}

pluginDevKit {
    config()
    compilerPlugin("compiler-plugin")
}
