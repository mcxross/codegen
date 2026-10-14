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

The CLI accepts schema version 1 only. `validate` and `--dry-run` run backend planning without writing files. Generation writes each target under `<output.directory>/<backend>/<target>/kotlin` and keeps a manifest of files it owns. `clean` removes files listed in one target's manifest, including when that target is no longer configured, while preserving unrelated files. An unknown field, duplicate JSON key, unknown backend, unsupported input kind, or output conflict fails generation.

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
