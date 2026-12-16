# Changelog

## Unreleased

### Changed

- The compiler plugin no longer depends on kotlinx-serialization, so it brings no third-party library into the Kotlin compiler. The Gradle plugin now reads and checks `kgene-mutants.json` with the JSON parser that ships with Gradle, and passes the rules to the compiler plugin in its `rulesData` option. The rules file format is unchanged. A broken rules file now fails when the compile task's options are resolved with the same messages as before.
- The compiler plugin option `rules=<path>` is replaced by `rulesData`. This only matters if you call the compiler plugin without the Gradle plugin.

## 0.2.0

### Added

- Android library and application modules. K-Gene mutates one build variant, `debug` by default, and runs that variant's local unit tests. Set the variant with `kgene { androidVariant = "devDebug" }` or `-Pkgene.androidVariant`. Custom mutant sources in `src/kgene/kotlin` are added to that variant.
- `excludeAnnotations` (`-Pkgene.excludeAnnotations`) skips functions and lambdas that carry a matching annotation. Compose's `@Composable` is skipped by default, because composables need UI tests to be checked at all.

### Fixed

- `kgeneRun` no longer fails in a module that has nothing to mutate, such as a module with only an Android manifest. It reports no mutants, and it no longer needs a JUnit engine on the test classpath when there are no mutants.
- Callable references passed to a mutated inline call (`filter(Order::paid)`, `filter(ids::contains)`) are copied with a parent, and their bound receivers are evaluated once, in argument order.
- A mutated inline call whose lambda copies would exceed 4,000 IR nodes is left unmutated instead of producing a method that is too large. The same applies to a custom `replaceCall` whose replacement can't inline a lambda that calls a suspend function or returns non-locally. Both are listed in the manifest on `#skipped=` lines, which the runner ignores.

- Mutating `x += n`, `x -= n`, `++x` or `--x` on an `Int` local variable no longer crashes the JVM backend (`ClassCastException` in `rewritePrefixIncrDecr`), and mutants of `++x` / `--x` are no longer silently dropped by the backend's increment optimisation.
- Mutating a call to an inline function (`filter`, `first`, `any`, ...) no longer turns its lambda into a regular lambda. A lambda that called a suspend function crashed the JVM backend (`AssertionError` in `retargetToSuspendView`), and one with a non-local `return` could not compile. Each branch of the mutant switch now gets its own copy of the lambda, so it stays inlined. The copies are independent declarations, so crossinline `suspend` lambdas (as taken by `Flow.filter`) no longer share one suspend view (`AssertionError` in `RecordEnclosingMethodsLowering`).

## 0.1.0

First release.

Verified on a production Kotlin Multiplatform codebase (~3,500 mutants, score within 1 point of the proof of concept).

### Added

- Kotlin compiler plugin that inserts switchable mutants, with the operators listed in the README, for Kotlin 2.2.0 and newer.
- Gradle plugin `com.infinum.kgene` with the `kgene { }` extension, the `kgeneRun` task and the `-Pkgene` flags. K-Gene is inactive unless the build runs with `-Pkgene`.
- Runner that executes only the tests covering each mutant and writes `kgene-report.html`, `.md` and `.json`.
- Custom mutants from `kgene-mutants.json` and replacement functions in `src/kgene/kotlin`.
- A mutant that crashes the test JVM (`OutOfMemoryError`, `StackOverflowError`) counts as killed instead of ending the run, and the JSON report names the error in `killedByError`.
- Every mutated module gets its own range of mutant ids, so modules that depend on each other can be mutated in one run.
- Generated sources, meaning files under the module's build directory such as KSP output, are not mutated. `kgene { mutateGenerated = true }` or `-Pkgene.mutateGenerated` mutates them too.
- A combined report for every module mutated in a build, written by the root project's `kgeneReport` task to `build/kgene/combined/` (HTML, Markdown and JSON), with failed and skipped modules listed.
- Published artifacts: `kgene-compiler-plugin`, `kgene-runtime`, `kgene-gradle-plugin` and `kgene-runner`.

### Fixed

- Coverage is recorded when the test compilation also compiles the main sources (a test source set that depends on a main source set, such as `jvmTest.dependsOn(jvmMain)`, or a test source directory that points at the main sources). That leaves a second, unmutated copy of the main classes in the test output, so the mutated main classes now come first on the runner's classpath. Test resources keep their precedence.

### Notes

- The compiler plugin parses custom rules with kotlinx-serialization-json as a plain `implementation` dependency instead of shading it. The compiler plugin classpath is separate from the developer's compile classpath, so it cannot clash with their copy. The version is 1.9.0, the newest one built for a Kotlin 2.2 stdlib; 1.10 and later need Kotlin 2.3 or newer, and the plugin runs inside Kotlin 2.2 compilers.
