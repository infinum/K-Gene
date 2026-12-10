import org.gradle.api.publish.maven.tasks.AbstractPublishToMaven

plugins {
    id("devkit.gradle")
}

dependencies {
    functionalTestRuntimeOnly("$group:gradle-plugin:$version")
}

tasks.withType<Test>().configureEach {
    dependsOn(":runner:installForFunctionalTest")
}

tasks.withType<AbstractPublishToMaven>().configureEach { enabled = false }
