<p align="center"><img src="docs/images/k-gene-icon.svg" width="120" alt="K-Gene icon"></p>

# K-Gene

K-Gene is mutation testing for Kotlin. A compiler plugin inserts small, switchable changes ("mutants") into your code at compile time, and a runner executes your tests against each one. A mutant that no test notices is a **survivor**, and each survivor points at a behaviour your tests don't pin down.

It works from one compile, so a run doesn't recompile per mutant, and it only runs the tests that actually reach a mutant.

## Install

K-Gene is published to Maven Central, not to the Gradle Plugin Portal, so add Maven Central to the plugin repositories in `settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

Then apply the Gradle plugin to a Kotlin JVM, multiplatform or Android module:

```kotlin
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("com.infinum.kgene") version "0.2.0"
}
```

Then run it:

```
./gradlew kgeneRun -Pkgene
```

K-Gene does nothing unless the build runs with `-Pkgene`, so normal builds and releases are never mutated.

- `-Pkgene` selects every module that applies the plugin.
- `-Pkgene=:domain,:data` selects only those modules.

In an Android library or application module, K-Gene mutates one build variant and runs that variant's local unit tests (`src/test`), the ones `testDebugUnitTest` runs. Instrumented tests (`src/androidTest`) are not run. The variant is `debug` unless you set `androidVariant`, which you need for a module with product flavours, such as `devDebug`.

The report lands in `<module>/build/kgene/report/` as `kgene-report.html`, `kgene-report.md` and `kgene-report.json`. For multiplatform modules with more than one JVM target, each target gets its own folder under `build/kgene/<target>/` and its own `kgeneRun<Target>` task.

## Combined report

Whenever a build runs `kgeneRun` with `-Pkgene`, the root project's `kgeneReport` task runs at the end and writes one report for every module mutated in that build to `build/kgene/combined/` in the root project, as `kgene-report.html`, `kgene-report.md` and `kgene-report.json`. It has its own folder so it never overwrites the report of a root project that is mutated itself.

- The totals add up every module: the score (detected / all mutants), the covered-only score, killed, survived, timed out, no coverage, mutants killed by a JVM error, tests and runtime.
- The table has one row per module, sorted by path, with its score, covered-only score, mutants, survivors, no-coverage mutants and runtime. Each row links to that module's own HTML report. A multiplatform module with more than one JVM target gets one row per target.
- With `--continue`, a module whose run fails is listed as failed with the runner's error, and the other modules still make it into the report. A selected module without a JVM target, or one that does not apply K-Gene, is listed as skipped. So is a selected module whose `kgeneRun` is not part of the build, for example when you run `./gradlew :a:kgeneRun -Pkgene`: it shows as skipped with "not run in this build".
- The JSON has the totals and a `modules` array. Each entry has `path`, `target`, `status` (`COMPLETED`, `FAILED` or `SKIPPED`), and for completed modules `reportPath` (the module's JSON report, relative to the root project), `score`, `coveredScore`, `counts`, `tests` and `runtimeMillis`.

Only reports written by the current build are read. Reports left over from earlier runs, for example of a module that is not selected this time, are never included.

## Configuration

Everything is optional.

```kotlin
kgene {
    operators = "MATH|NEGATE_.*"
    fullMatrix = false
    timeoutFloor = 2_000
    excludeCalls = listOf("com\\.example\\.Logger\\..*")
    excludeFunctions = listOf("com\\.example\\..*\\.toString")
    rules = layout.projectDirectory.file("kgene-mutants.json")
    customSources = layout.projectDirectory.dir("src/kgene/kotlin")
    mutateGenerated = false
    excludeAnnotations = listOf("androidx\\.compose\\.runtime\\.Composable")
    androidVariant = "debug"
}
```

| `kgene { }` | `-P` override | Default | What it does |
|---|---|---|---|
| `operators` | `-Pkgene.operators=<regex>` | all | Runs only the operators whose name matches the regular expression. |
| `fullMatrix` | `-Pkgene.fullMatrix[=true]` | `false` | Runs every covering test for each mutant to list all the tests that catch it, instead of stopping at the first. |
| `timeoutFloor` | `-Pkgene.timeoutFloor=<ms>` | `2000` | Minimum time a mutant may run before it counts as timed out. |
| `excludeCalls` | `-Pkgene.excludeCalls=<regex>` | none | Regular expressions for fully qualified callees whose calls are never removed by `REMOVE_CALL`. Logging and printing calls are excluded by default, and setting this replaces that default. |
| `excludeFunctions` | `-Pkgene.excludeFunctions=<regex>` | none | Regular expressions for fully qualified functions that are never mutated. |
| `rules` | `-Pkgene.rules=<path>` | `kgene-mutants.json` | JSON file of [custom mutants](docs/custom-mutants.md). |
| `customSources` | `-Pkgene.customSources=<dir>` | `src/kgene/kotlin` | Replacement functions used by custom mutants. |
| `mutateGenerated` | `-Pkgene.mutateGenerated[=true]` | `false` | Also mutates generated sources. By default, files under the module's build directory, such as KSP output in `build/generated/ksp`, are not mutated. |
| `excludeAnnotations` | `-Pkgene.excludeAnnotations=<regex>` | none | Regular expressions for fully qualified annotations. A function or lambda that carries a matching annotation is never mutated, nor is anything inside it. Compose's `@Composable` is excluded by default, and setting this replaces that default. |
| `androidVariant` | `-Pkgene.androidVariant=<name>` | `debug` | The Android build variant that is mutated and whose unit tests run. |
| | `-Pkgene.classes=<regex>` | all | Runs only the test classes whose fully qualified name matches the regular expression. |

A `-P` flag always wins over the `kgene { }` value.

## Operators

| Operator | What it changes |
|---|---|
| `CONDITIONAL_BOUNDARY_OR_NEGATE` | A comparison to its neighbours: `<` to `<=` or `>=`, `<=` to `<` or `>`, and so on. |
| `NEGATE_EQUALITY` | `==` to `!=`. |
| `NEGATE_CONDITIONAL` | `if (c)` to `if (!c)`. |
| `REMOVE_NEGATION` | `!x` to `x`. |
| `LOGICAL` | `&&` to `\|\|` and `\|\|` to `&&`. |
| `MATH` | `plus`/`minus`, `times`/`div` and `inc`/`dec` swapped. |
| `SWAP_FUNCTION` | A function for its opposite: `first`/`last`, `min`/`max`, `take`/`drop`, `sorted`/`sortedDescending`, `startsWith`/`endsWith`, and similar pairs. |
| `RETURN_VALUE` | A returned value to `!value`, `0`, `""`, `null` or an empty collection. |
| `REMOVE_CALL` | A call made as a statement (a `Unit` call) is skipped. |
| `DROP_CALL` | A call that returns its input unchanged is dropped: `abs()`, `negate()`, `trim()`, `distinct()`, `reversed()`, `stripTrailingZeros()`. |
| `SKIP_WHEN_BRANCH` | A `when` branch is skipped. |
| `NULL_PATH` | `?:` always takes its default, and `?.` treats its receiver as null. |
| `ROUNDING_MODE` | A `RoundingMode` entry to its neighbour, such as `HALF_UP` to `HALF_DOWN` or `CEILING` to `FLOOR`. |
| `SCALE` | The scale argument of `setScale`, `divide`, `round` and similar calls plus one. |
| `COPY_FIELD` | An argument dropped from a data class `copy()`. |
| `SWAP_ARGUMENTS` | Two neighbouring arguments of the same type swapped. |
| `CUSTOM` | Your own [custom mutants](docs/custom-mutants.md). |

## Limitations

- When K-Gene mutates a call to an inline function, such as `filter { }` or `any { }`, every branch of the mutant switch gets its own copy of the lambda so that it stays inlined. Lambdas nested in other mutated calls are copied again for each outer branch. If the copies of one call would exceed 4,000 IR nodes, K-Gene leaves that call unmutated. The mutants inside its lambdas are kept. The manifest lists each skipped call on a `#skipped=` line with the file, line, function and reason.
- A custom `replaceCall` rule that swaps an inline function for a function that doesn't inline the lambda is skipped at call sites where the lambda calls a suspend function or makes a non-local `return`, because such a lambda can only compile when it is inlined. These sites are also listed on `#skipped=` lines.

## Reading the score

The JSON report's `score` is the fraction of mutants the tests detected, from `0` to `1`: `detected / total`. A mutant counts as detected when a test fails or times out. Mutants that no test reaches are reported as `NO_COVERAGE` and count against the score. The console summary and the HTML report also show a covered-only score, which leaves the uncovered mutants out.

A mutant that crashes the test JVM, for example with an `OutOfMemoryError` or a `StackOverflowError`, counts as killed, and the run goes on with the next mutant. Its JSON entry names the error in `killedByError`, which is `null` for every other mutant.

## Working with an AI agent

The report is built to be read by a coding agent:

1. Run `./gradlew kgeneRun -Pkgene`.
2. Read `build/kgene/report/kgene-report.json`. Every entry in `mutants` has a `status`, the `file` and `line`, the `code` snippet, the `change` that was made and a `note`. The ones to work on have `"status": "SURVIVED"`.
3. For each survivor, write a test that fails when that change is made. `NO_COVERAGE` mutants need a test that reaches the code at all.
4. Run it again and confirm the survivors are gone.

## Support

| | Supported |
|---|---|
| Kotlin | 2.2.0 or newer, tested through 2.5.0 |
| Gradle | 9.2 or newer |
| JDK | 17 or newer |
| Android Gradle plugin | Tested with 9.4, with built-in Kotlin. Local unit tests only. |

See [docs/versioning.md](docs/versioning.md) for how Kotlin versions are covered.

## Samples

[`samples/basic`](samples/basic) is a Kotlin JVM module with built-in and custom mutants, and [`samples/multiplatform`](samples/multiplatform) is the same idea on a multiplatform module. Publish K-Gene locally with `./gradlew publishToMavenLocal`, then run a sample from the repository root with `./gradlew -p samples/basic kgeneRun -Pkgene`.

## Documentation

- [Getting started](docs/getting-started.md)
- [Custom mutants](docs/custom-mutants.md)
- [Versioning](docs/versioning.md)
- [Changelog](CHANGELOG.md)

## Building K-Gene

K-Gene is built with Gradle 9.9.3 and JDK 17 or newer. `./gradlew build` builds and tests everything, `./gradlew detekt dokkaGenerate` runs the static checks and generates the API docs, and `./gradlew publishToMavenLocal` installs the artifacts into `~/.m2`.

## Contributing

We believe that the community can help us improve and build a better product.
Please refer to our [contributing guide](CONTRIBUTING.md) to learn about the types of contributions we accept and the process for submitting them.

To ensure that our community remains respectful and professional, we defined a [code of conduct](CODE_OF_CONDUCT.md) that we expect all contributors to follow. To report a security issue, see our [security policy](SECURITY.md).

We appreciate your interest and look forward to your contributions.

## License

```text
Copyright 2026 Infinum

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```

## Credits

Maintained and sponsored by [Infinum](https://infinum.com).

<div align="center">
    <a href='https://infinum.com'>
    <picture>
        <source srcset="https://assets.infinum.com/brand/logo/static/white.svg" media="(prefers-color-scheme: dark)">
        <img src="https://assets.infinum.com/brand/logo/static/default.svg" alt="Infinum">
    </picture>
    </a>
</div>
