# Versioning

## K-Gene

K-Gene follows [semantic versioning](https://semver.org). The version lives in `VERSION_NAME` in the root `gradle.properties`, and `GROUP` is `com.infinum.kgene`. Every artifact is released together under the same version:

| Artifact | Purpose |
|---|---|
| `com.infinum.kgene` (plugin marker) and `kgene-gradle-plugin` | The Gradle plugin. |
| `kgene-compiler-plugin` | The Kotlin compiler plugin, one jar that holds the build for every supported Kotlin version. |
| `kgene-runtime` | The switch the mutants read at run time. |
| `kgene-runner` | Runs the tests against each mutant and writes the report. |

Releases are listed in [CHANGELOG.md](../CHANGELOG.md).

## Releasing

1. Set `VERSION_NAME` in `gradle.properties`, rename the changelog's `Unreleased` heading to the version, and update the version in the README, the getting-started guide and the samples.
2. Push to `main` and wait for the quality checks to pass.
3. Upload every artifact with one command. It needs a Central Portal user token in the `mavenCentralUsername` and `mavenCentralPassword` Gradle properties, and the signing key in `~/.gradle/gradle.properties`:

   ```bash
   ORG_GRADLE_PROJECT_mavenCentralUsername=<token user> ORG_GRADLE_PROJECT_mavenCentralPassword=<token password> ./gradlew publishToMavenCentral
   ```

   The runtime and the Gradle plugin are separate included builds, so Central shows one deployment for them each and one for the compiler plugin and the runner.
4. Check the deployments at [central.sonatype.com/publishing](https://central.sonatype.com/publishing) and publish them. `publishAndReleaseToMavenCentral` uploads and publishes in one step.
5. Tag the release commit with the version and push the tag.

## Kotlin versions

The compiler plugin supports Kotlin 2.2.0 and newer. It is built with the JetBrains Compiler Plugin DevKit, which publishes one compiler plugin artifact for a range of Kotlin versions and lets the Kotlin Gradle plugin choose the matching variant. The range starts at `kotlinMin` in `gradle/libs.versions.toml` and the build is tested against Kotlin 2.5.0.

When a new Kotlin version ships, add it to the DevKit configuration, run the samples against it with `scripts/check-sample-score.sh <sample> <kotlinVersion>`, and list it in the README support table.

The runtime and the runner are compiled for Kotlin 2.2 and JVM 17, so they load in any supported build.

## Gradle and JDK

The Gradle plugin is checked against Gradle 9.2.0, the lowest supported version. The JDK floor is 17.
