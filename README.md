# Codegen

Codegen is an extensible code generation framework for **Kotlin Multiplatform (KMP)**. Backends translate source definitions into Kotlin code; the framework handles configuration, validation, generation plans, and output files.

It currently supports **Sui and Aptos**, with backends that generate Kotlin bindings for Move smart contracts. Other backends can be added through the same framework interfaces.

## Table of contents

- [The framework](#the-framework)
- [Current backends](#current-backends)
- [Try it](#try-it)
- [Build and verify](#build-and-verify)
- [License](#license)

## The framework

- **Shared generation engine:** validates configuration, plans changes before writing, and tracks generated files so cleanup preserves unrelated files.
- **CLI, Gradle plugin, and library API:** generate from the command line, integrate generation into a build, or embed the engine in another tool.
- **Backend extension point:** each backend owns its input formats and rendering. Register a `ChainBackend<C>` with `BackendRegistry`; see [backend authoring](docs/backend-authoring.md).

## Current backends

| Backend | Inputs | Generated API |
| --- | --- | --- |
| Sui | Local package summaries or an on-chain package | Ksui PTB function wrappers and type descriptors; call results can feed subsequent commands. |
| Aptos | Local JSON module ABIs or on-chain modules | Kaptos entry-function payload builders, typed view requests, and supported struct/enum models. |

Generated bindings handle contract identifiers and argument encoding. Your application controls signing, gas, and transaction submission. The bindings depend on the corresponding Sui or Aptos runtime; the generator itself stays out of the application's runtime dependency graph.

The current runtimes support JVM, Apple Silicon macOS, and iOS. The Aptos runtime also supports Intel macOS. See [type support and limitations](docs/hardening-migration.md).

Sui targets can also generate a native Swift package for iOS and macOS apps. It builds transactions through `CodegenSuiRuntime`, the Swift package in this repository, on top of ksui's SuiKit framework. See [Swift packages](docs/usage.md#swift-packages-sui).

## Try it

From this checkout, generate bindings for the included Sui and Aptos fixtures:

```bash
./gradlew :codegen-cli:generateSample
```

The [sample configuration](codegen.sample.json) writes Kotlin files, and a Swift package for the Sui target, to `build/generated-sample/`. For example, the generated Aptos counter API lets a consumer build a call and a view request:

```kotlin
import com.acme.generated.aptos.counter.CounterModule
import xyz.mcxross.kaptos.model.AccountAddress

val payload = CounterModule.create(42uL).payload()
val history = CounterModule.history(AccountAddress.fromString("0x1"))
// Execute history with a Kaptos ViewService to obtain AptosResult<List<ULong>>.
```

To generate from your own configuration:

```bash
./gradlew :codegen-cli:runJvm --args="generate --config $PWD/codegen.json"
```

The CLI also supports `validate`, `generate --dry-run`, and `clean --target backend:target`. The Gradle plugin, `xyz.mcxross.codegen`, adds generated sources and the required runtime dependency to your project. See [CLI and Gradle setup](docs/usage.md) and the [configuration schema](config/codegen.schema.json).

## Build and verify

Requires JDK 17; use the included Gradle wrapper.

```bash
./gradlew check
./gradlew publishAllPublicationsToConformanceRepository
```

`check` validates module boundaries and public APIs, compiles generated consumers, and tests them against recorded DeepBook, Decibel, and framework inputs without submitting transactions. Publication writes to the local `build/release-repository`. [CI](.github/workflows/verify.yml) also compiles the native consumer and links the native CLI.

Additional Python test runners in `scripts/` are local-only, ignored by Git, and absent from clones and CI. See the [test plan](docs/artifact-test-plan.md), [recorded results](docs/test-results/2026-09-30.md), and [corpus guide](test-fixtures/corpus/README.md) for coverage and fixture maintenance.

## License

Licensed under the [Apache License 2.0](LICENSE).
