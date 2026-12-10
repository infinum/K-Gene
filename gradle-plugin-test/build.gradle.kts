plugins {
    id("devkit.gradle")
}

dependencies {
    functionalTestRuntimeOnly("$group:gradle-plugin:$version")
}

tasks.withType<Test>().configureEach {
    dependsOn(":runner:installForFunctionalTest")
}
