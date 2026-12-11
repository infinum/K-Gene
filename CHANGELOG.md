# Changelog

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
- Published artifacts: `kgene-compiler-plugin`, `kgene-runtime`, `kgene-gradle-plugin` and `kgene-runner`.

### Fixed

- Coverage is recorded when the test compilation also compiles the main sources (a test source set that depends on a main source set, such as `jvmTest.dependsOn(jvmMain)`, or a test source directory that points at the main sources). That leaves a second, unmutated copy of the main classes in the test output, so the mutated main classes now come first on the runner's classpath. Test resources keep their precedence.

### Notes

- The compiler plugin parses custom rules with kotlinx-serialization-json as a plain `implementation` dependency instead of shading it. The compiler plugin classpath is separate from the developer's compile classpath, so it cannot clash with their copy. The version is 1.9.0, the newest one built for a Kotlin 2.2 stdlib; 1.10 and later need Kotlin 2.3 or newer, and the plugin runs inside Kotlin 2.2 compilers.
