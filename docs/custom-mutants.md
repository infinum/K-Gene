# Custom mutants

A custom mutant is a change you expect the tests to catch, written down with a name and the reason it matters. K-Gene compiles each one into the module next to the built-in mutants and reports it with the `CUSTOM` operator, so it shows up in the **Custom mutants** card of the HTML report.

The [`samples/basic`](../samples/basic) module has a complete working set: `kgene-mutants.json` for the rules and `src/kgene/kotlin` for the replacement functions.

## Setup

Apply the Gradle plugin (`id("com.infinum.kgene")`) and put the files in the module that holds the code to mutate:

| File | Default location | `kgene { }` | `-P` override |
|---|---|---|---|
| Rules | `<module>/kgene-mutants.json` | `rules = layout.projectDirectory.file("...")` | `-Pkgene.rules=<path>` |
| Replacement functions (optional) | `<module>/src/kgene/kotlin` | `customSources = layout.projectDirectory.dir("...")` | `-Pkgene.customSources=<dir>` |

The replacement folder is added to the module's main (or `jvmMain`) sources only during a K-Gene run (`-Pkgene`), so the functions can use the module's `internal` types and never ship.

```
./gradlew kgeneRun -Pkgene -Pkgene.operators=CUSTOM
```

`-Pkgene.operators=CUSTOM` runs only the custom mutants. Add `-Pkgene.fullMatrix` to see every test that catches each one.

## Rule format

```json
{
  "mutants": [
    {
      "name": "Cash limit one penny higher",
      "description": "A cash payment one penny over the limit must be rejected.",
      "target": { "module": ":billing", "package": "com.example.billing.**", "class": "PaymentValidator", "function": "validate*" },
      "action": "wrapCall",
      "call": "**.maxCashLimit",
      "with": "com.example.billing.kgene.onePennyMore"
    }
  ]
}
```

- `name`: shown as the change in the report. Keep it short and specific.
- `description`: what a test should check. It's shown with every mutant from this rule.
- `target`: where the rule applies. Every field is optional, and an empty target means the whole module.
  - `module`: Gradle path.
  - `package`: package of the file.
  - `class`: simple or fully qualified name of the enclosing class.
  - `function`: the enclosing named function; lambdas count as their enclosing function.
- Patterns are globs: `*` matches within one name segment, `**` matches across dots, `?` matches one character, and `|` separates alternatives.

## Actions

| `action` | Fields | What it does |
|---|---|---|
| `removeCall` | `call` | Skips a call made as a statement (a `Unit` call). |
| `replaceCall` | `call`, `with` | Calls `with` instead. It receives every argument of the original call in order, receivers first, and must return the same type. |
| `wrapCall` | `call`, `with` | Passes the call's result through `with(result)`. Works on property reads too (`**.isBalanceEnough`). |
| `returnValue` | `value` | Returns a fixed value from the target functions: `true`, `false`, a number, a quoted string, `null`, or `empty` (an empty List, Set or Map). Returns that already give that value are skipped. |
| `wrapReturn` | `with` | Passes each returned value through `with(value)`. |
| `replaceConstant` | `from`, `to` | Replaces a literal, such as `"100"` to `"99"`. Constants inside string templates are left alone. |
| `replaceEnum` | `from`, `to` | Replaces an enum entry, such as `"RoundingMode.HALF_UP"` to `"RoundingMode.DOWN"`. |

`call` matches the callee's fully qualified name. For a member that's `pkg.Class.function`, for an extension `pkg.function`, and for a property read `pkg.Class.property`.

## Replacement functions

Plain top-level Kotlin functions in the custom sources folder, see `samples/basic/src/kgene/kotlin` for working ones:

```kotlin
package com.example.billing.kgene

internal fun onePennyMore(limit: BigDecimal): BigDecimal = limit + "0.01".toBigDecimal()
internal fun noCashRounding(amount: BigDecimal, denomination: BigDecimal, mode: RoundingMode): BigDecimal = amount
```

## When a rule is wrong

- **A rule that names a missing or mismatched function fails the compile** with the rule's name, the signatures it found and how arguments are passed.
- **A rule that matches no code** shows "matched no code" in the report. The manifest records the site count for every rule (`#rule=` lines in `build/kgene/mutants.tsv`).
