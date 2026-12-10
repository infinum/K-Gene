plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.gradle.maven.publish)
}

sourceSets {
    main {
        kotlin.exclude("io/kgene/**")
        resources.exclude("kgene/**")
    }
}
