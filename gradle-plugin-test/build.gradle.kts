import org.gradle.api.publish.maven.tasks.AbstractPublishToMaven

plugins {
    id("devkit.gradle")
}

dependencies {
    functionalTestRuntimeOnly("$group:gradle-plugin:$version")
}

tasks.withType<Test>().configureEach {
    dependsOn(":runner:installForFunctionalTest")
    systemProperty("kgene.test.latest-kotlin-version", libs.versions.kotlin.get())
}

tasks.withType<AbstractPublishToMaven>().configureEach { enabled = false }
