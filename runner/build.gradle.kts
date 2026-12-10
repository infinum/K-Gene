import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.gradle.maven.publish)
    alias(libs.plugins.dokka)
    alias(libs.plugins.detekt)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        languageVersion = KotlinVersion.KOTLIN_2_2
        apiVersion = KotlinVersion.KOTLIN_2_2
    }
}

tasks.withType<JavaCompile>().configureEach { options.release = 17 }

configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("${property("GROUP")}:kgene-runtime")).using(module("${property("GROUP")}:runtime:${property("VERSION_NAME")}"))
    }
}

val fixture: SourceSet by sourceSets.creating

dependencies {
    compileOnly("${property("GROUP")}:kgene-runtime:${property("VERSION_NAME")}")
    compileOnly(libs.junit.platform.launcher)

    testImplementation("${property("GROUP")}:kgene-runtime:${property("VERSION_NAME")}")
    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.platform.launcher)
    testImplementation(fixture.output)

    "fixtureImplementation"("${property("GROUP")}:kgene-runtime:${property("VERSION_NAME")}")
    "fixtureImplementation"(libs.junit.jupiter)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("kgene.fixture.classes", fixture.output.classesDirs.asPath)
}

apply(from = "../gradle/maven-publish.gradle")
apply(from = "../gradle/dokka.gradle")
apply(from = "../gradle/detekt.gradle")
