# K-Gene Library Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the K-Gene proof of concept (tag `poc`) into a publishable library: one Gradle plugin line, Kotlin 2.2.0+, built on the JetBrains Compiler Plugin DevKit.

**Architecture:** The DevKit composite build from JetBrains' `compiler-plugin-template` (`devkit` branch) has these parts:
- `compiler-plugin` (a multi-release jar covering 2.2.0–2.5.0) and `runner` live in the main build.
- `runtime` (the companion library) and `gradle-plugin` are included builds.
- The POC's IR code, runner and report are moved, split and renamed, not rewritten.
- The init script becomes `KgeneSupportPlugin : DevKitSupportPlugin`.

**Tech Stack:** Kotlin 2.5.0, Gradle 9.9.3, Compiler Plugin DevKit 0.2.0, JUnit Platform 6.1.3, vanniktech maven publish 0.37.0, Dokka 2.3.1, detekt 1.23.8, tapmoc, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-10-kgene-library-design.md`

**Reference checkouts (read-only):**
- `/private/tmp/claude-501/s/423629318077/scratchpad/devkit-template`: template, `devkit` branch.
- `/private/tmp/claude-501/s/423629318077/scratchpad/devkit`: DevKit source and `docs/spec.md`.
- `/Users/thisaay/Developer/android/Infinum/arkive`: CI and publishing source.

Re-clone the first two if they're gone:
- `git clone --depth 1 -b devkit https://github.com/Kotlin/compiler-plugin-template`
- `git clone --depth 1 https://github.com/Kotlin/compiler-plugin-dev-kit`

## Global Constraints

- Group `com.infinum.kgene`, version `0.1.0`, Apache 2.0. Packages are `com.infinum.kgene.*` (replacing `io.kgene.*`).
- Plugin id: `com.infinum.kgene`. Artifacts: `kgene-gradle-plugin`, `kgene-compiler-plugin`, `kgene-runtime`, `kgene-runner`.
- Supported Kotlin: `cliVersions("2.2.0")` through the latest release (2.5.0). The structure must allow adding 2.6.0 via `kotlin.compilerVersion`.
- Developer floor: Gradle 9.2, JDK 17. The Gradle plugin is checked with `tapmoc { gradle("9.2.0") }`.
- Our build uses Gradle 9.9.3, Temurin 25, Kotlin 2.5.0, DevKit 0.2.0, vanniktech 0.37.0, Dokka 2.3.1, detekt 1.23.8, JUnit 6.1.3. Look up the latest GitHub Actions majors when writing workflows.
- `runtime` and `runner` compile at language/API version 2.2 and JVM target 17.
- `explicitApi()` on `gradle-plugin` and `runtime`. `compiler-plugin` and `runner` are `internal` wherever possible.
- K-Gene does nothing unless the build runs with `-Pkgene`. `-Pkgene=:a,:b` selects modules; a bare `-Pkgene` selects every module that applies the plugin.
- Defaults:
  - rules file: `<module>/kgene-mutants.json`
  - replacement functions: `<module>/src/kgene/kotlin`
  - output: `<module>/build/kgene/`
  - reports: `kgene-report.{md,json,html}`
- No client names anywhere in the repo.
- Commits: no `Co-Authored-By` or other AI-attribution trailer (repo owner's rule).

## Review Focus

1. **A normal build with the plugin applied but no `-Pkgene`.** Expect compiled classes with no `kgeneCheck` calls, no runtime dependency, no `kgeneRun` task. Pinned in Task 6.
2. **A project on Kotlin 2.1.x.** Expect a build failure whose message names the 2.2.0 minimum, not a silent no-op or a cryptic resolution error. Pinned in Task 6.
3. **Tests that fail in the baseline run.** Expect them to be excluded from every mutant's covering set and listed in the report, as in the POC, not counted as kills. Pinned in Task 5.
4. **A malformed `kgene-mutants.json`, or a rule whose function doesn't exist.** Expect a compile error naming the file and the rule. A rule that matches no code shows up in the report as "matched no code". Pinned in Task 4.
5. **Configuration cache on** (the template enables it). Expect `kgeneRun` to work and reuse the cache. A module with no JUnit Platform engine on its test classpath must fail with a message saying so. Pinned in Task 6.

---

### Task 1: DevKit build skeleton

Replace the POC build with the template's structure. Leave the POC sources in place until later tasks move them.

**Files:**
- Delete: `build.gradle.kts`, `compiler-plugin/build.gradle.kts`, `runtime/build.gradle.kts`, `runner/build.gradle.kts`, `compiler-plugin/src/main/resources/META-INF/services/*` (the DevKit generates registration)
- Create (copied from the template, then renamed):
  - `settings.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`
  - `build-logic/**`, `build-logic-settings/**`
  - `compiler-plugin/build.gradle.kts`
  - `runtime/{build,settings}.gradle.kts`
  - `gradle-plugin/{build,settings}.gradle.kts`
  - `gradle-plugin-test/build.gradle.kts`
  - `runner/build.gradle.kts`
- Modify: `gradle/wrapper/gradle-wrapper.properties` (9.9.3), `.gitignore` (add `.idea/`, `local.properties`)

**Interfaces:**
- Produces:
  - convention plugins `devkit.compiler` and `devkit.gradle`;
  - `fun DevKitPropertiesDsl<*>.config()` in `build-logic/src/main/kotlin/com/infinum/kgene/build/devkit.kt`, calling `cliVersions("2.2.0", betaAndRc = BetaAndRc.NONE)` (or the DevKit's equivalent for stable only) and `companionLibrary("runtime")`, with no `ideaVersions`;
  - a version catalog with `kotlin = "2.5.0"` and `kotlinMin = "2.2.0"`, as the KGP for the `runtime` included build.
- Group and version are set in `build-logic-settings` (`gradle.lifecycle.beforeProject`) from `gradle.properties` `GROUP=com.infinum.kgene` and `VERSION_NAME=0.1.0`.

- [ ] **Step 1:** Delete the old build files and copy the template structure. Rename `org.jetbrains.kotlin.compiler.plugin.template` to `com.infinum.kgene`, `plugin-annotations` to `runtime`, and `SimplePlugin` to `Kgene`. Set the catalog versions from Global Constraints.
- [ ] **Step 2:** Make `runtime` a JVM-only KMP module (`jvm()` only). Add a stub `public fun kgeneCheck(id: Int): Boolean = false` in `runtime/src/jvmMain/kotlin/com/infinum/kgene/runtime/Kgene.kt`. Add stub `KgeneSupportPlugin`, `KgeneCommandLineProcessor` and `KgeneComponentRegistrar` classes that register nothing.
- [ ] **Step 3: Verify that the DevKit builds every version.** Run `./gradlew build --dry-run | grep -c compileKotlin` and then `./gradlew build`. Expected: BUILD SUCCESSFUL, with compile tasks present for every release from 2.2.0 to 2.5.0 (`./gradlew :compiler-plugin:tasks --all | grep -i k2` lists them). If the DevKit can't cover 2.2.0 with KGP 2.5.0, stop and report: the spec's range depends on this.
- [ ] **Step 4:** Commit with the message `Replace POC build with the DevKit composite build`.

### Task 2: Runtime companion library

**Files:**
- Modify: `runtime/src/jvmMain/kotlin/com/infinum/kgene/runtime/Kgene.kt`, ported from `runtime/src/main/kotlin/io/kgene/runtime/Kgene.kt`
- Delete: `runtime/src/main/`
- Test: `runtime/src/jvmTest/kotlin/com/infinum/kgene/runtime/KgeneTest.kt`

**Interfaces:**
- Produces, used by the IR code (Task 3) and the runner (Task 5):
  - `public object KgeneState { @JvmField @Volatile public var active: Int; @JvmField @Volatile public var recording: Boolean; public fun hit(id: Int); public fun drainHits(): IntArray }`
  - `public fun kgeneCheck(id: Int): Boolean`
  - JVM class `com.infinum.kgene.runtime.KgeneKt`

- [ ] **Step 1: Write the failing tests.**
  - `activeIdReturnsTrue`: `active = 7` → `kgeneCheck(7)` is true and `kgeneCheck(8)` is false.
  - `recordingCollectsHitsOnce`: `recording = true`; call `kgeneCheck(3)` twice and `kgeneCheck(1)` once → `drainHits()` is `[1, 3]`, and a second `drainHits()` is `[]`.
  - `notRecordingCollectsNothing`.
  - Reset `KgeneState` in `@AfterTest`.
- [ ] **Step 2:** Run `./gradlew -p runtime jvmTest`. Expected: FAIL against the stub.
- [ ] **Step 3:** Port the POC code. Add `explicitApi()`, and turn on ABI validation as in the template.
- [ ] **Step 4:** Run `./gradlew -p runtime jvmTest`. Expected: PASS.
- [ ] **Step 5:** Commit with the message `Port the runtime as the DevKit companion library`.

### Task 3: Compiler plugin port, split and version shims

Move the POC IR code into `compiler-plugin/src/commonMain/kotlin/com/infinum/kgene/compiler/` and split `KgeneIrExtension.kt` (814 lines) by responsibility. Behaviour must not change.

**Files:**
- Create:
  - `KgeneCommandLineProcessor.kt`, `KgeneComponentRegistrar.kt` (from `KgeneRegistrar.kt`; options manifest, idOffset, excludeCalls, excludeFunctions, module, rules)
  - `KgeneIrExtension.kt` (entry point and `MutatingTransformer` wiring only)
  - `Operators.kt` (the built-in operator catalogue and its replacement builders)
  - `CustomRuleMutations.kt` (`customCallReplacements`, `customReturnOptions`, `customEnumReplacement`, replaceConstant, removeCall, `inScope`, `matchesCall`, `resolveFunction`)
  - `ManifestWriter.kt` (TSV rows, the 9th `note` column, and `#rule=` lines)
  - `Compat.kt` (`expect` declarations) plus `actual` files in the `versionHierarchy` source folders
- Delete: `compiler-plugin/src/main/`
- Test:
  - `compiler-plugin/src/commonTest/data/box/*.kt`
  - `compiler-plugin/src/commonTestFixtures/kotlin/com/infinum/kgene/compiler/{config.kt,runners/AbstractJvmBoxTest.kt}`
  - `compiler-plugin/src/generateTests/kotlin/com/infinum/kgene/compiler/GenerateTests.kt` (box tests only, no diagnostics, no JS)

**Interfaces:**
- Consumes: the runtime's `kgeneCheck` (`com.infinum.kgene.runtime.KgeneKt`).
- Produces:
  - Compiler option names, unchanged from the POC: `manifest`, `idOffset`, `excludeCalls`, `excludeFunctions`, `module`, `rules`.
  - Plugin id `kgene`.
  - Manifest format unchanged: tab-separated `id, file, line, operator, original, mutated, function, class, note`, plus `#rule=name\tdescription\taction\tsites` lines.
  - `internal object ManifestWriter { fun write(file: File, mutants: List<MutantRecord>, rules: List<CustomRule>) }`.
  - The test config sets `manifest` to a temp file, which tests read through a fixture helper `lastManifest(): List<String>`.

- [ ] **Step 1: Write the failing box tests.** Each `box()` returns `"OK"` and runs with the runtime on the classpath:
  - `arithmetic.kt`: `fun add(a: Int, b: Int) = a + b`. With `KgeneState.active = -1`, `add(2, 3) == 5`. With `active = 0` (the first mutant in the file), `add(2, 3) != 5`.
  - `conditionals.kt`: `if (x > 0)`. A boundary mutant flips the result for `x = 0`.
  - `returns.kt`: a `Boolean` return mutated to `true`/`false`.
  - `stringTemplate.kt`: a constant inside `"$x 100"` produces no mutant. The manifest has no row for line N.
  - `excludeFunctions.kt`: with `excludeFunctions=toString`, the manifest has no rows inside `toString`.
- [ ] **Step 2:** Run `./gradlew :compiler-plugin:generateTests :compiler-plugin:check`. Expected: FAIL (the stub registers nothing).
- [ ] **Step 3:** Move and split the POC code into the files above. Change only packages and file boundaries.
- [ ] **Step 4:** Compile every target. Wherever an IR API differs between releases, add a `versionHierarchy { split(...) }` (or `splitDev`) with `expect`/`actual` functions in `Compat.kt`. Known candidates are `pluginId` on the registrar and the `arguments`/`parameters` IR API. The shared code calls only the `Compat` functions.
- [ ] **Step 5:** Run `./gradlew :compiler-plugin:check`. Expected: PASS on every Kotlin version target.
- [ ] **Step 6:** Commit with the message `Port the IR mutator to the DevKit and split it by responsibility`.

### Task 4: Custom rules on kotlinx-serialization

**Files:**
- Modify: `compiler-plugin/src/commonMain/kotlin/com/infinum/kgene/compiler/CustomRules.kt`
- Test: `compiler-plugin/src/commonTest/kotlin/com/infinum/kgene/compiler/CustomRulesTest.kt`, plus box tests `customReturnValue.kt` and `customReplaceCall.kt`

**Interfaces:**
- Produces: `internal object CustomRules { fun read(file: File): List<CustomRule> }`. `CustomRule` and `CustomAction` (the 7 actions) keep the POC's fields. Remove the hand-written `Json` object.

Plan note: the spec says to shade kotlinx-serialization. Add it as a plain `implementation` dependency instead. The compiler plugin classpath is separate from the developer's compile classpath, so it can't clash with their copy. Record this in the CHANGELOG under "Notes".

- [ ] **Step 1: Write the failing tests.**
  - `parsesAllSevenActions`: a JSON fixture with one rule per action → 7 rules with the expected `action` and `target` globs.
  - `globMatching`: `glob("com.acme.**")` matches `com.acme.a.B` and `glob("com.acme.*")` doesn't. `|` alternatives work.
  - `malformedJsonFailsWithFileName`: the error message contains the file path and the JSON error position.
  - `unknownActionFails`: the message names the rule and lists the valid actions.
  - Box test `customReplaceCall.kt`: a rule replacing `kotlin.math.max` with `min` creates a mutant whose `note` column equals the rule's description.
  - Box test `missingReplacementFunction.kt`: compiling fails with the POC's message listing the signatures found.
- [ ] **Step 2:** Run `./gradlew :compiler-plugin:check`. Expected: the new tests FAIL.
- [ ] **Step 3:** Replace the parser with `@Serializable` DTOs mapped to `CustomRule`, and add kotlinx-serialization-json (latest) to `implementation`.
- [ ] **Step 4:** Run `./gradlew :compiler-plugin:check`. Expected: PASS.
- [ ] **Step 5:** Commit with the message `Parse custom rules with kotlinx-serialization`.

### Task 5: Runner module

**Files:**
- Create:
  - `runner/src/main/kotlin/com/infinum/kgene/runner/{Main.kt,Options.kt,Manifest.kt,Baseline.kt,MutantExecutor.kt,Report.kt}`, split from the POC `Main.kt`/`Report.kt` by these names
  - `runner/src/main/resources/kgene/report.html`, moved
- Delete: `runner/src/main/kotlin/io/`
- Test: `runner/src/test/kotlin/com/infinum/kgene/runner/{ManifestTest,ReportJsonTest,OptionsTest,RunnerEndToEndTest}.kt`

**Interfaces:**
- Consumes: the Task 3 manifest format and the Task 2 `KgeneState`.
- Produces, used by Task 6:
  - main class `com.infinum.kgene.runner.MainKt`
  - CLI args, unchanged: `--manifest --report-dir --project-dir --module --test-root… --classes --timeout-floor --operators --full-matrix`
  - Exit code 0 on success; exit code 2 with the message `kgene: no JUnit Platform engine found on the test classpath` when discovery finds no engine.

- [ ] **Step 1: Write the failing tests.**
  - `ManifestTest`: a fixture with 3 rows (one with a `note`) and 1 `#rule=` line → 3 `MutantInfo` and 1 `RuleInfo`. An `--operators` regex filters the rows.
  - `ReportJsonTest`: 2 killed, 1 survived, 1 no-coverage → JSON `score == 66.7`, plus `rules[0].sites`, `killed` and `survived`, and a `note` on the mutant.
  - `OptionsTest`: missing `--manifest` → error `missing --manifest`.
  - `RunnerEndToEndTest`: a fixture source set `src/fixture` holds a function calling `kgeneCheck(0)` and three JUnit 5 tests: one kills mutant 0, one ignores it, and one always fails. The test runs the runner's entry point in-process (refactor `main` into `run(options): Int`), with a hand-written one-row manifest and the fixture classes as `--test-root`. Expected:
    - mutant 0 is killed;
    - the always-failing test is listed under `baselineFailing`, and isn't counted as a kill or used in any covering set.
- [ ] **Step 2:** Run `./gradlew :runner:test`. Expected: FAIL.
- [ ] **Step 3:** Move and split the POC code into the files above. Rename the template resource marker to `/*KGENE_DATA*/null` (it already is), and add the no-engine exit. Set language/API version to 2.2.
- [ ] **Step 4:** Run `./gradlew :runner:test`. Expected: PASS.
- [ ] **Step 5:** Commit with the message `Port the runner and report into the library build`.

### Task 6: Gradle plugin

Port `kgene.init.gradle` into the plugin, then delete the init script.

**Files:**
- Create:
  - `gradle-plugin/src/main/kotlin/com/infinum/kgene/gradle/KgeneSupportPlugin.kt`
  - `KgeneExtension.kt`
  - `KgeneSelection.kt` (parses `-Pkgene`)
  - `KgeneRunTask.kt`
- Delete: `kgene.init.gradle`
- Test:
  - `gradle-plugin-test/src/functionalTest/kotlin/com/infinum/kgene/gradle/{KgeneProject.kt,KgenePluginTest.kt}`
  - `gradle-plugin/src/test/kotlin/com/infinum/kgene/gradle/KgeneSelectionTest.kt`

**Interfaces:**
- Consumes: runner CLI and main class (Task 5), compiler options (Task 3), runtime companion (Task 2).
- Produces:
  - `public class KgeneSupportPlugin : DevKitSupportPlugin(PluginInfo.PLUGIN_INFO)`
  - `public abstract class KgeneExtension` with `Property`/`ListProperty` fields `operators: Property<String>`, `fullMatrix: Property<Boolean>` (false), `timeoutFloor: Property<Long>` (2000), `excludeCalls: ListProperty<String>`, `excludeFunctions: ListProperty<String>`, `rules: RegularFileProperty`, `customSources: DirectoryProperty`, registered as `kgene`
  - `internal fun selectedModules(value: String?): KgeneSelection`, where `KgeneSelection` is `None | All | Modules(Set<String>)`
  - task `kgeneRun` (group `verification`)
- `-Pkgene.<name>` properties override the extension values.

- [ ] **Step 1: Write the failing tests.**
  - `KgeneSelectionTest`: `null` → `None`, `""` → `All`, `":a, :b"` → `Modules(setOf(":a", ":b"))`.
  - `KgenePluginTest` (on `AbstractDevKitGradleProject`, project: one class plus one JUnit 5 test):
    - `noFlagMeansNoMutation`: `build` succeeds, `kgeneRun` doesn't exist, and `javap -c` on the main class (or a byte scan) contains no `kgeneCheck`.
    - `flagRunsMutationAndWritesReports`: `kgeneRun -Pkgene` succeeds, and `build/kgene/report/kgene-report.json` exists with `mutants > 0`.
    - `moduleListSkipsOtherModules`: a two-module project with `-Pkgene=:a` → only `:a:kgeneRun` exists.
    - `configurationCacheReused`: `kgeneRun -Pkgene --configuration-cache` twice → the second output contains `Reusing configuration cache`.
    - `kotlin21Fails`: the project's Kotlin is set to 2.1.21 → build fails, and the output contains `2.2.0`. If the DevKit's own error doesn't say this, add a check in `apply` that does.
    - `noJunitPlatformFails`: a test source set with only JUnit 4 and no vintage engine → `kgeneRun` fails with the Task 5 message.
    - `kmpJvmTargetSupported`: a KMP project with `jvm()` → `jvmKgeneRun`, or `kgeneRun` per the POC naming, works.
- [ ] **Step 2:** Run `./gradlew :gradle-plugin-test:functionalTest -p gradle-plugin test`. Expected: FAIL.
- [ ] **Step 3:** Implement the plugin.
  - Apply only when `isApplicable` and the module is selected; otherwise add no options, dependencies or tasks.
  - In `applyToCompilation`, return the compiler options for `main` compilations of JVM and KMP-`jvm` targets.
  - Add `customSources` to the main source set when the directory exists.
  - `KgeneRunTask` is a `JavaExec` subclass with typed `@Input`/`@InputFiles` properties, so the configuration cache works.
  - Resolve the launcher version from the test runtime classpath's `junit-platform-engine` at configuration time, through a `Provider`.
  - Add `tapmoc { gradle("9.2.0") }` and `explicitApi()`.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit with the message `Add the com.infinum.kgene Gradle plugin and drop the init script`.

### Task 7: Neutral samples

**Files:**
- Delete: the old client example
- Create:
  - `samples/basic/{settings,build}.gradle.kts`
  - `samples/basic/src/main/kotlin/com/infinum/kgene/sample/invoice/{Money.kt,Invoice.kt,Discount.kt,Tax.kt}`
  - `samples/basic/src/test/kotlin/...InvoiceTest.kt`
  - `samples/basic/kgene-mutants.json`
  - `samples/basic/src/kgene/kotlin/com/infinum/kgene/sample/invoice/kgene/InvoiceMutants.kt`
  - `samples/multiplatform/**`: the same invoice code under `commonMain`, with `jvm()` only
  - `samples/expected-score.properties` (`basic.score=<value>`, `multiplatform.score=<value>`)
  - `scripts/check-sample-score.sh <sample> <kotlinVersion>`

**Interfaces:**
- Consumes: plugin id `com.infinum.kgene` from `mavenLocal()` (`./gradlew publishToMavenLocal`) via `pluginManagement`.
- Produces: the score file and script that Task 9's CI matrix calls. The script reads `kgene-report.json` and fails if the score is more than 3 points from the expected value.

- [ ] **Step 1:** Write the invoice code and tests. Use `BigDecimal` money, rounding to the currency's minor unit with `HALF_EVEN`, percentage and fixed discounts, and tax. Use round-number test amounts in a few places on purpose, so mutants survive (for example, no test for rounding at exactly .5).
- [ ] **Step 2:** Write `kgene-mutants.json` with one rule per action (7 rules), and the replacement functions they need.
- [ ] **Step 3:** Run `./gradlew publishToMavenLocal`, then `./gradlew -p samples/basic kgeneRun -Pkgene`. Expected:
  - a report exists;
  - all 7 rules have `sites > 0`;
  - at least one built-in and one custom mutant survive.
  Record the score in `expected-score.properties`. Do the same for `samples/multiplatform`.
- [ ] **Step 4:** Run `scripts/check-sample-score.sh basic 2.2.21`, then the same with `2.5.0`, with `-Pkotlin.version` overriding the sample's Kotlin. Expected: exit 0 for both.
- [ ] **Step 5:** Commit with the message `Replace the client example with neutral invoice samples`.

### Task 8: Publishing, docs and quality (from Arkive)

**Files:**
- Create:
  - `gradle/maven-publish.gradle`, `gradle/dokka.gradle`, `gradle/detekt.gradle`, `config/detekt/{detekt.yml,detekt-explicit-api.yml}` (from Arkive)
  - per-module `gradle.properties` with `POM_ARTIFACT_ID`/`POM_NAME`/`POM_DESCRIPTION`
  - `LICENSE`, `README.md`, `CHANGELOG.md`
  - `docs/getting-started.md`, `docs/versioning.md`
- Modify:
  - root `gradle.properties`: `mavenCentralPublishing=true`, `POM_URL=https://github.com/infinum/K-Gene`, SCM, `POM_LICENCE_NAME=The Apache Software License, Version 2.0`, developer Infinum
  - `docs/custom-mutants.md` (new paths and package names)

- [ ] **Step 1:** Port Arkive's publish, signing, Dokka and detekt scripts.
  - Map `SONATYPE_USERNAME`/`SONATYPE_PASS` to `mavenCentralUsername`/`mavenCentralPassword`.
  - If the DevKit's publishing for `compiler-plugin` conflicts with vanniktech, keep the DevKit's and apply Arkive's POM and signing to it.
- [ ] **Step 2:** Run `./gradlew publishToMavenLocal`. Expected: `~/.m2/repository/com/infinum/kgene/` contains all 4 artifacts plus the plugin marker `com.infinum.kgene.gradle.plugin`, and the POMs carry the Infinum and SCM fields.
- [ ] **Step 3:** Run `./gradlew detekt dokkaGenerate`. Expected: no findings, and docs are generated. If detekt 1.23.8 fails to parse Kotlin 2.5 sources, write that in the README and pin the newest detekt that works.
- [ ] **Step 4:** Write the README:
  - one-line install and `./gradlew kgeneRun -Pkgene`
  - `kgene { }` options and the `-P` overrides
  - the operator list (from `Operators.kt`)
  - the AI workflow (read `kgene-report.json`, then write tests for survivors)
  - the support table (Kotlin 2.2.0+, Gradle 9.2+, JDK 17)
  - a link to `docs/custom-mutants.md`
- [ ] **Step 5:** Commit with the message `Add publishing, docs and quality checks`.

### Task 9: CI and Renovate

**Files:**
- Create:
  - `.github/workflows/quality_checks.yml`
  - `.github/workflows/dependency-submission.yml`
  - `.github/workflows/renovate.yml`
  - `renovate.json` (extends `github>infinum/android-renovate-config`, reviewer `thisAAY`, from Arkive)

- [ ] **Step 1:** Write `quality_checks.yml` with these jobs:
  1. `checks`: wrapper validation, then `detekt`, then `build` (includes the compiler-plugin tests for every Kotlin version, runner tests and plugin functional tests).
  2. `samples`: depends on `checks`. Runs `publishToMavenLocal`, then a matrix of `kotlin: [2.2.21, 2.3.21, 2.4.21, 2.5.0]` × `gradle: [9.2.0, 9.9.3]` × `sample: [basic, multiplatform]`, calling `scripts/check-sample-score.sh`.
  - Temurin 25, and `gradle/actions/setup-gradle` at the latest major.
- [ ] **Step 2:** Validate the workflows with `actionlint`. Expected: no errors.
- [ ] **Step 3:** Commit with the message `Add CI and Renovate`. Don't push: the repo owner decides when to push to github.com/infinum/K-Gene.

### Task 10: End-to-end check on a real project

**Files:** none in this repo.

- [ ] **Step 1:** Run `./gradlew publishToMavenLocal`.
- [ ] **Step 2:** In a throwaway real-world project worktree (never the main checkout), add `mavenLocal()` to `pluginManagement`. Apply `id("com.infinum.kgene") version "0.1.0"` to `:sdk:domain:logic`, and copy the POC's rules there (`git show poc:` for the old client example).
- [ ] **Step 3:** Run `./gradlew :sdk:domain:logic:kgeneRun -Pkgene`. Expected: the score is within 1 point of the POC's last run (88.4%, 3,547 mutants, 15 custom), and the HTML report opens.
- [ ] **Step 4:** Remove the worktree. Write the result in the CHANGELOG under "Verified on" without naming the client.
