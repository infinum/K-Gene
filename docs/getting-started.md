# Getting started

## 1. Apply the plugin

```kotlin
// build.gradle.kts of the module you want to test
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("com.infinum.kgene") version "0.1.0"
}
```

The plugin is on Maven Central and the Gradle Plugin Portal marker resolves through `gradlePluginPortal()` and `mavenCentral()`. To try a local build, run `./gradlew publishToMavenLocal` in the K-Gene repository and add `mavenLocal()` to `pluginManagement { repositories { ... } }`.

The module needs JUnit 5 or newer tests and Kotlin 2.2.0 or newer.

## 2. Run it

```
./gradlew kgeneRun -Pkgene
```

`-Pkgene=:a,:b` limits the run to some modules. Without `-Pkgene` K-Gene is inactive.

Open `build/kgene/report/kgene-report.html`. The score is the share of mutants your tests detected, and the survivors are the changes no test noticed.

## 3. Act on the survivors

Each survivor lists the file, the line, the code and the change that was made. Write a test that fails for that change, then run K-Gene again. `kgene-report.md` and `kgene-report.json` carry the same data for agents and scripts.

## 4. Narrow the run

- `-Pkgene.classes=<regex>` runs only the matching test classes.
- `-Pkgene.operators=<regex>` runs only the matching operators, for example `-Pkgene.operators=MATH|ROUNDING_MODE`.
- `kgene { excludeCalls = ...; excludeFunctions = ... }` keeps logging and similar code out of the mutation set.

See the [README](../README.md#configuration) for every option, and [custom mutants](custom-mutants.md) to describe domain-specific changes of your own.
