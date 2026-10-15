# CLI and Gradle usage

Codegen can run from this checkout with `./gradlew :codegen-cli:runJvm --args="generate --config $PWD/codegen.sample.json"`. On Apple Silicon macOS, build a standalone executable with `./gradlew :codegen-cli:linkDebugExecutableMacosArm64`; it is written to `codegen-cli/build/bin/macosArm64/debugExecutable/codegen.kexe`. The `codegen` commands below assume that executable is on your PATH.

## Configuration and CLI

Create `codegen.json` (or pass another path with `--config`). Paths in JSON are relative to the config file. [The sample configuration](../codegen.sample.json) generates both chains; [the JSON Schema](../config/codegen.schema.json) describes the built-in configuration fields.

```json
{
  "schemaVersion": 1,
  "output": {
    "directory": "./generated",
    "kotlin": { "basePackage": "com.acme.generated" }
  },
  "chains": {
    "sui": {
      "options": { "privateFunctions": "entry", "dependencies": "rootOnly" },
      "targets": {
        "counter": {
          "input": { "kind": "packageSummaries", "path": "./move/sui/counter" },
          "packageId": "@local-pkg/counter"
        }
      }
    },
    "aptos": {
      "options": { "functions": ["entry", "view"] },
      "targets": {
        "counter": {
          "input": { "kind": "moduleAbi", "path": "./abi/aptos/counter.json" }
        }
      }
    }
  }
}
```

```bash
codegen validate --config codegen.json
codegen generate --config codegen.json --dry-run
codegen generate --config codegen.json
codegen generate --config codegen.json --target aptos:counter
codegen clean --config codegen.json --target aptos:counter
```

The CLI accepts schema version 1 only. `validate` and `--dry-run` run backend planning without writing files. Generation writes each target under `<output.directory>/<backend>/<target>/kotlin`, plus `swift` for [Swift packages](#swift-packages-sui), and keeps a manifest of files it owns. `clean` removes files listed in one target's manifest, including when that target is no longer configured, while preserving unrelated files. An unknown field, duplicate JSON key, unknown backend, unsupported input kind, or output conflict fails generation.

Sui inputs support `packageSummaries` for a local Move package and `exportedSummaries` for an exported summary directory. `dependencies: "rootOnly"` skips dependency modules; `"all"` includes them. Aptos inputs support `moduleAbi` for one JSON ABI, including a REST response with an `abi` wrapper, and `moduleAbiDirectory` for JSON ABI files at one publishing address. Binary `.mv` and script `.abi` files are outside this input contract.

Network inputs fetch definitions from a chain. Sui uses [GraphQL package definitions](https://raw.githubusercontent.com/MystenLabs/sui/main/crates/sui-indexer-alt-graphql/schema.graphql); Aptos uses the [fullnode REST API](https://aptos.dev/build/apis/fullnode-rest-api). For example, put these targets under the corresponding entries in `chains`:

```json
{
  "sui": { "targets": { "coin": {
    "input": { "kind": "onChainPackage", "packageId": "0x2", "network": "mainnet" },
    "modules": ["coin"]
  } } },
  "aptos": { "targets": { "chain": {
    "input": { "kind": "onChainModule", "address": "0x1", "module": "chain_id", "network": "mainnet" }
  } } }
}
```

Aptos also supports `accountModules` with `address` and `network` to fetch every module at that address. Sui resolves `packageId` as an exact package object ID, so an upgrade requires supplying the new package ID. Networks are `mainnet`, `testnet`, or `devnet`. Use `network: "custom"` with `url` for another HTTPS endpoint or a localhost HTTP node. The custom Aptos URL is the REST `/v1` base; the Sui URL is the GraphQL endpoint. `validate` and `--dry-run` fetch network data during planning. A fetch error leaves generated files intact.

Network targets fetch on every Gradle run because on-chain ABI content can change without a local file change. Use local ABI or package-summary inputs for reproducible offline builds. Sui network input generates the requested package's own modules; `dependencies: "all"` requires exported summaries.

Sui `u128` and `u256` arguments use `UByteArray` values of exactly 16 and 32 bytes in little-endian order. An `object::ID` argument uses a hexadecimal object ID and is encoded as a 32-byte pure value. A `UID` is not a pure argument; use `MoveInput.Existing` when a prior transaction command produces one. Compilation checks generated Kotlin syntax and types. To validate call behavior, serialize a generated PTB and use Sui's `serialized-tx-kind --dev-inspect` command against the target network; this simulates the call without submitting it.

A target can override a module object's generated name with `kotlin.symbols`, keyed by canonical `<address>::<module>` identity. For example, `"0x42::counter": "CounterClient"` produces `CounterClient`. Overrides must be valid Kotlin identifiers and cannot collide after case folding. Chain defaults are overridden by target options; option lists replace rather than append.

## Swift packages (Sui)

A Sui target can also produce a Swift package for iOS and macOS apps. Set `output.swift` to the location of the codegen Swift runtime, and add a `swift` block to each target that should have a package:

```json
{
  "schemaVersion": 1,
  "output": {
    "directory": "./generated",
    "kotlin": { "basePackage": "com.acme.generated" },
    "swift": { "runtime": { "path": "../codegen" } }
  },
  "chains": {
    "sui": {
      "targets": {
        "counter": {
          "input": { "kind": "packageSummaries", "path": "./move/sui/counter" },
          "packageId": "@local-pkg/counter",
          "swift": { "moduleName": "SuiCounter" }
        }
      }
    }
  }
}
```

- `runtime.path` is a checkout of this repository, relative to the config file. A released runtime uses `{ "url": "…", "version": "…" }` instead.
- The package is written to `<output.directory>/sui/<target>/swift/<moduleName>/`. `moduleName` defaults to `Sui` plus the target name in PascalCase.
- Kotlin sources are generated beside it when `output.kotlin` is set. Leave `output.kotlin` out for Swift-only output; Aptos targets then report an error, since they generate only Kotlin.

The runtime, `CodegenSuiRuntime`, is the `Package.swift` at the root of this repository. It builds transactions through SuiKit, ksui's Apple framework, which it resolves from [ksui's Swift package](https://github.com/mcxross/ksui). To use a ksui checkout instead, set `CODEGEN_KSUI_PATH` to it; the directory must be named `ksui`. Add `SUIKIT_LOCAL_BUILD=1` to use that checkout's own build from `./gradlew :suikit:assembleSuiKitReleaseXCFramework`.

Add the generated package to an app as a local package, then call the generated functions:

```swift
import CodegenSuiRuntime
import SuiCounter

let tx = SuiTransaction()
try CounterModule.increment(tx, counter: counterId)
try CounterModule.batchSet(tx, counter: counterId, values: [1, 2, 3])
// Resolve object inputs with SuiKit, then sign tx.builder's transaction.
```

- **Two forms per function.** One takes plain Swift values. The other takes `MoveInput` values, so each argument can be a new value or `.existing(argument)` from an earlier command.
- **Types** follow the Kotlin bindings, except that `Option<T>` is `T?` (a nested option is `T??`). `u128` and `u256` are `[UInt8]` of exactly 16 and 32 little-endian bytes. A parameter typed by a type parameter takes a `MoveValue`.
- **Errors.** Calls throw `CodegenSuiError` for an invalid value instead of crashing.
- **Names shared with SuiKit.** SuiKit also exports GraphQL types named `MoveType`, `MoveValue` and `MoveVisibility`. In a file that imports both modules, write `CodegenSuiRuntime.MoveValue`, or add `import enum CodegenSuiRuntime.MoveValue`.

To check the Swift output, `swift test` at the repository root runs the runtime's encoding tests. `./gradlew :consumer-fixture:verifySwiftSui` generates the recorded corpus as Swift, builds every package, and checks that the PTB oracle scenarios and the DeepBook lifecycle give the same transaction bytes as the generated Kotlin. CI runs both on macOS.

## Gradle plugin

Publish the artifacts locally with `./gradlew publishToMavenLocal`, or use a repository containing the same version. The plugin ID is `xyz.mcxross.codegen`.

For a local publication, configure the consumer's `settings.gradle.kts`:

```kotlin
pluginManagement {
  repositories { mavenLocal(); gradlePluginPortal() }
}

dependencyResolutionManagement {
  repositories {
    mavenLocal()
    mavenCentral()
  }
}
```

```kotlin
plugins {
  kotlin("multiplatform") version "2.4.20"
  id("xyz.mcxross.codegen") version "0.1.0"
}

codegen {
  basePackage.set("com.acme.generated")
  sui {
    target("counter") {
      input.packageSummaries(layout.projectDirectory.dir("move/sui/counter"))
      packageId.set("@local-pkg/counter")
    }
  }
  aptos {
    target("counter") {
      input.moduleAbi(layout.projectDirectory.file("abi/aptos/counter.json"))
    }
  }
}
```

The plugin registers `generateCodegenSuiCounter`, `generateCodegenAptosCounter`, and aggregate `generateCodegen`. It adds each generated directory to the selected Kotlin source set and adds that chain's runtime dependency. The default source set is `main` for Kotlin/JVM and `commonMain` for Kotlin Multiplatform. Each target has an independent output directory. Local inputs use cacheable Gradle tasks.

The same target blocks accept `input.onChainPackage("0x2", "mainnet")` for Sui, `input.accountModules("0x1", "mainnet")` for Aptos, or `input.onChainModule("0x1", "chain_id", "mainnet")` for one Aptos module. Local inputs retain independent task caching; network inputs refetch each run.

The verified consumer build uses Gradle 8.13, Kotlin 2.4.20, and JVM 17. The TestKit suite covers Kotlin/JVM and Multiplatform plugin application, configuration-cache reuse, and relocated build-cache reuse on that combination.

The plugin exposes only the `codegen` extension. The new CLI accepts only the versioned configuration.
