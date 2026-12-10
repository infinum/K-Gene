plugins {
    alias(libs.plugins.kotlin.multiplatform.min)
    alias(libs.plugins.gradle.maven.publish)
}

kotlin {
    explicitApi()

    jvm()
}
