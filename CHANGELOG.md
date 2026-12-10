# Changelog

## Unreleased

### Notes

- The compiler plugin parses custom rules with kotlinx-serialization-json as a plain `implementation` dependency instead of shading it. The compiler plugin classpath is separate from the developer's compile classpath, so it cannot clash with their copy. The version is 1.9.0, the newest one built for a Kotlin 2.2 stdlib; 1.10 and later need Kotlin 2.3 or newer, and the plugin runs inside Kotlin 2.2 compilers.
