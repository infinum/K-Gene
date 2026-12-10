# K-Gene library design

Date: 2026-12-10. Status: draft, waiting for approval.

## Intent

K-Gene is a mutation testing tool for Kotlin. Free Pitest needs the paid Arcmutate plugin for Kotlin, and mutflow is slow. K-Gene compiles every mutant into the code once (mutant schemata) and runs the tests in one warm JVM. It runs only the tests that cover each mutant, fastest first. The main users are AI agents: a weekly run, or a check that filters AI-written tests and pushes the mutation score up.

The proof of concept works. It is tagged `poc` in this repo and was tried on a real KMP project. This design turns it into a library that anyone can add with one Gradle plugin line. It is published by Infinum from https://github.com/infinum/K-Gene.

## Goals

- A developer adds one line, `plugins { id("com.infinum.kgene") version "0.1.0" }`, and runs `./gradlew kgeneRun`. They never pick a compiler artifact themselves.
- It works on every Kotlin release from 2.2.0 to the latest (2.5.0 today), and on Kotlin 2.6 once that ships.
- It works on Kotlin JVM modules and on the JVM target of KMP modules.
- It keeps everything the POC does: all operators, full-matrix mode, custom mutants (JSON rules plus Kotlin replacement functions), and the Markdown, JSON and HTML reports.
- It uses Arkive's CI and publishing setup, adapted.
- It uses the latest stable version of every tool and library in our build.

## Non-goals for 0.1

- Kotlin 2.0 and 2.1, and Gradle below 9.2. The DevKit rules these out.
- Android unit tests (AGP variants), Kotlin/Native and JS targets.
- A Gradle Plugin Portal listing. Arkive publishes its plugin marker to Maven Central only, and K-Gene does the same.
- IDE integration. Mutants only exist in `-Pkgene` builds, so the IDE never sees K-Gene.

## Anti-goals

- A plugin that silently does nothing on a Kotlin version we don't support. It must fail with a clear message instead.
- Client code in the public repo. The client example from the POC is deleted, not cleaned.

## Approaches considered

1. **JetBrains Kotlin Compiler Plugin DevKit. Picked.** One source tree with per-version source folders. It publishes one multi-release jar, and Gradle picks the right variant when dependencies resolve. It's the direction JetBrains is taking: kotlinx-rpc's main branch has moved to it. The costs: it is experimental (0.2.0), developers need Gradle 9.2+, and the supported Kotlin range is a rolling window of 5 minors.
2. **One compiler artifact per Kotlin version (the released kotlinx-rpc model).** Works back to Kotlin 2.0 and on older Gradle, but means 21 artifacts per release and hand-written version selection. It's not picked, because supporting Kotlin 2.0/2.1 isn't worth it.
3. **One artifact with compat modules inside (Metro).** Needs hand-written dispatch for each API change.

## Developer requirements

| | Minimum |
|---|---|
| Kotlin | 2.2.0 |
| Gradle | 9.2 (the DevKit's floor) |
| JDK running Gradle | 17 (Gradle 9's floor) |
| Tests | anything on the JUnit Platform |

## Artifacts

All under group `com.infinum.kgene`, version `0.1.0`, Apache 2.0.

| Artifact | What it is |
|---|---|
| `kgene-gradle-plugin` (id `com.infinum.kgene`) | Built on `DevKitSupportPlugin`. Adds the compiler plugin, the runtime, the mutants source folder and the `kgeneRun` task. Replaces `kgene.init.gradle`. |
| `kgene-compiler-plugin` | The IR plugin: one multi-release jar holding a variant for each supported Kotlin version. |
| `kgene-runtime` | `kgeneCheck(id)` and the coverage state. A DevKit companion library, built at language version 2.2. |
| `kgene-runner` | Runs the baseline and the mutants, and writes the reports. It only runs on the test classpath, built at language version 2.2. |

## Build structure

We follow the DevKit's recommended composite build, the layout of JetBrains' `compiler-plugin-template` (`devkit` branch):

- The main build uses the latest KGP (2.5.0) for the compiler plugin and the runner.
- The companion library (`kgene-runtime`) is an included build on an older KGP. The Gradle support plugin is an included build too.
- `pluginDevKit { cliVersions(min = "2.2.0") }` declares the range. With KGP 2.5.0 this structure covers 2.2.0 to 2.6.0 (DevKit spec: −3 / +1 minors). 2.6 is added through the Build Tools API `kotlin.compilerVersion` once it ships.
- The compiler APIs that differ between versions use `versionHierarchy { split(...) }`. Examples are the `arguments`/`parameters` IR API and the required `pluginId`. Each split gives source folders such as `pre240Main`/`post240Main`. The shared code calls only those.
- The DevKit compiles and tests the plugin against every release in the range, as separate Gradle targets.
- **Rolling window.** When Kotlin 2.7 ships, we move to KGP 2.6+, the floor moves to 2.3, and the release notes say Kotlin 2.2 is dropped. Renovate opens the PR for each new Kotlin release.

## The Gradle plugin

- It applies only when the build is run with `-Pkgene`. Normal builds and the developer's published code never contain mutants.
- `-Pkgene=a,b` mutates those modules. A bare `-Pkgene` mutates every module that applies the plugin. Each module's mutants run against that module's own tests, as in the POC.
- An extension `kgene { }` holds what the POC took as `-P` flags: `operators`, `fullMatrix`, `timeoutFloor`, `excludeCalls`, `excludeFunctions`, `rules`, `customSources`. `-P` flags still override it for one-off and AI runs.
- The defaults stay as they are: rules in `kgene-mutants.json`, replacement functions in `src/kgene/kotlin`, output in `build/kgene/`.
- It registers `kgeneRun` per module, for Kotlin JVM modules and for the `jvm` target of KMP modules.
- We build it with Gradle 9.9.3, but compile it against the Gradle 9.2 API, with the tapmoc plugin as the DevKit does (`tapmoc { gradle("9.2.0") }`). So it can't use anything newer by accident. CI runs the samples on Gradle 9.2 to prove it.

## Repo layout

```
build-logic/, build-logic-settings/   DevKit build setup, from the template
compiler-plugin/        IR plugin, with versionHierarchy source folders
runner/                 runner + report.html
runtime/                companion library (included build)
gradle-plugin/          com.infinum.kgene (included build)
samples/basic/          neutral JVM sample with tests, rules and replacement functions
samples/multiplatform/  KMP sample, jvm target only
docs/                   custom-mutants.md, getting-started, versioning
config/detekt/          from Arkive
```

Packages move from `io.kgene.*` to `com.infinum.kgene.*`.

## Sample

The new sample is a small, neutral library with no client terms: an invoice calculator (line totals, percentage and fixed discounts, tax, rounding to a currency's minor unit) plus its tests. It's money code, so the operators and custom mutants have something real to find. It also has a `kgene-mutants.json` and a replacement-functions file that show each of the seven actions. On purpose, the sample tests leave a few mutants alive, so the report shows survivors.

## Clean-up of the POC code

- `explicitApi()` on the Gradle plugin and runtime. The compiler plugin and runner stay internal.
- Split `KgeneIrExtension.kt` (814 lines) into an operator catalogue, the custom-rule handling and the manifest writer.
- Swap the hand-written JSON parser for kotlinx-serialization, shaded into the compiler plugin so it can't clash with the developer's copy. The runner keeps its own small JSON writer.
- Tests:
  - compiler plugin: the DevKit's test framework, which runs per Kotlin version;
  - runner: manifest parsing and the report JSON;
  - Gradle plugin: the DevKit's Gradle test fixtures on the samples.
- README with quick start, the AI workflow, and the operator list; plus LICENSE (Apache 2.0) and CHANGELOG.

## Decisions settled after review

- **Test frameworks.** Anything that runs on the JUnit Platform works: JUnit 5/6, JUnit 4 through vintage, and Kotest through its Platform engine. The runner keeps the POC's logic: it matches the project's `junit-platform-engine` version. If there's no JUnit Platform on the test classpath, `kgeneRun` fails with a clear message.
- **Pass bar across Kotlin versions.** The sample has one expected score, and each Kotlin version must land within ±3 points of it, with no crashes and no compile errors. Mutant counts may differ, because the IR differs between versions. One golden manifest, on the newest Kotlin, catches operator regressions.
- **Publishing prerequisites.** Before the first release we confirm that the `com.infinum` namespace on Maven Central (already used by Arkive) covers `com.infinum.kgene`, and that the signing keys are in the repo's secrets.

## CI and publishing (from Arkive)

- `quality_checks.yml`:
  - wrapper validation, then detekt;
  - build, and the DevKit's per-version compiler-plugin tests;
  - a sample job matrix: Kotlin {2.2.21, 2.3.21, 2.4.21, 2.5.0} × Gradle {9.2, latest}, running `kgeneRun` on both samples and checking the score.
- `dependency-submission.yml` and `renovate.yml` with `renovate.json` extending `infinum/android-renovate-config`.
- `maven-publish.gradle`:
  - vanniktech `com.vanniktech.maven.publish`, group/version from `gradle.properties`;
  - Infinum POM, SCM pointing at github.com/infinum/K-Gene;
  - signing only when keys are present;
  - Sonatype credentials from `SONATYPE_USERNAME`/`SONATYPE_PASS`.
  - If the DevKit's own publishing setup conflicts with vanniktech, the DevKit's wins for the compiler plugin, with Arkive's POM and signing settings kept.
- Dokka for the public API, plus ABI validation on the Gradle plugin and runtime.
- Releases are manual, as in Arkive: `./gradlew publishToMavenCentral`.

## Tool versions (latest stable on 2026-12-10)

| Tool | Version |
|---|---|
| Gradle (our build) | 9.9.3 |
| JDK for the build | Temurin 25 |
| Kotlin (our build) | 2.5.0 |
| Compiler Plugin DevKit | 0.2.0 |
| vanniktech maven publish | 0.37.0 |
| Dokka | 2.3.1 |
| detekt | 1.23.8 (2.0 is still alpha) |
| JUnit Platform / Jupiter | 6.1.3 |
| GitHub Actions | latest major of each action, checked when written |

Renovate keeps these current after that.

## Left to the builder

- Where the `versionHierarchy` splits fall, found by compiling every target.
- The sample's exact numbers and which mutants it leaves alive.
- Whether detekt 1.23.8 can parse Kotlin 2.5 sources. If it can't, use the newest detekt that can, and note it.

## Risks

- **The DevKit is experimental (0.2.0).** Its API can change between releases. We pin it, and Renovate PRs show what breaks. If it's abandoned, the per-version artifact model (approach 2) is the fallback; developers' build lines don't change.
- **Gradle 9.2 floor.** Projects still on Gradle 8 can't use K-Gene until they upgrade.
- **The repo is private now.** Publishing waits until it's public. Nothing in this design depends on that.
