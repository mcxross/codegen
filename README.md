# Move Kotlin Codegen

Generate Kotlin clients from local Sui package summaries, local Aptos module ABIs, or package definitions fetched from either chain. The generator has a shared planning and output engine, with separate chain backends and compiled runtime libraries. Configuration uses schema version 1.

## Modules

- `codegen-core`: configuration, backend registry, planning, diagnostics, and owned output writing
- `codegen-network`: multiplatform HTTP transport for network inputs
- `codegen-move`: shared Move type and identity model
- `codegen-sui` and `codegen-aptos`: chain-specific input adapters and source renderers
- `runtime-sui` and `runtime-aptos`: compiled APIs used by generated clients
- `codegen-cli`: JVM and native command-line frontend
- `gradle-plugin`: one generation task per configured target

The runtime artifacts depend on their respective SDKs. Generator modules do not appear in a generated client's runtime dependency graph.

An additional backend implements `ChainBackend<C>` with a typed serializer and returns a `PlanningResult`; it does not write files. Register it in the CLI composition root and add a Gradle DSL/task adapter if that frontend should expose it. Native CLI backends are linked at build time. The core engine and existing backends need no chain-specific changes.

[Backend authoring guidance](docs/backend-authoring.md) covers registration, diagnostics, Gradle inputs, runtime requirements, and version changes.

## Build and verify

```bash
./gradlew check
./gradlew :consumer-fixture:compileKotlinJvm :consumer-fixture:compileKotlinMacosArm64
./gradlew :codegen-cli:linkDebugExecutableMacosArm64
./gradlew publishAllPublicationsToConformanceRepository
```

`codegen-cli/build/bin/macosArm64/debugExecutable/codegen.kexe` is the Apple Silicon executable. The library modules declare JVM, Apple Silicon macOS, iOS arm64, and iOS simulator arm64 variants. Modules other than `runtime-sui` also retain Intel macOS; the combined consumer fixture excludes Intel macOS because published Ksui 3.0.0 has no matching artifact. Native executables are linked for the build host.

[The artifact test plan](docs/artifact-test-plan.md) defines release gates, the hardening matrix, and testnet scenarios. The consumer fixture also compiles a recorded testnet corpus containing all modules in a pinned DeepBook V3 package, selected Sui framework modules, supported Aptos framework modules, a Sui PTB oracle, and Decibel. All 119 Decibel module ABIs are assessed; 118 modules compile as consumers, covering 451 entry/view functions. `check` replays these inputs offline and runs generated-client and encoding tests; it never submits transactions.

[CI](.github/workflows/verify.yml) runs the module checks, ABI checks, native consumer compilation, native CLI linking, and artifact publication. The publication task writes to `build/release-repository`; it does not upload artifacts to a public registry.

The tracked consumer fixture also provides a read-only Testnet view check:

```bash
./gradlew :consumer-fixture:aptosTestnetView
```

The Python integration, isolated-consumer, and mutation runners are maintainer-local tools in the ignored `scripts/` directory. They are not included in a clone and are not run by CI. Their recorded results remain available in the [latest execution report](docs/test-results/2026-09-30.md), including measured coverage and remaining boundaries. See the [corpus guide](test-fixtures/corpus/README.md) for refreshing the tracked fixtures.

[The hardening migration guide](docs/hardening-migration.md) describes explicit options, typed Aptos objects, structured views, SDK targets, and the distinction between repository checks and local test tools.

## Configuration and CLI

Create `codegen.json` (or pass another path with `--config`). Paths in JSON are relative to the config file. [The sample configuration](codegen.sample.json) generates both chains; [the JSON Schema](config/codegen.schema.json) describes the built-in configuration fields.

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

## Aptos support boundary

Entry functions produce a typed `EntryCall` with a Kaptos payload builder; the caller handles signers, gas, signing, and submission. View functions produce a typed `ViewRequest` executed through a caller-supplied Kaptos `ViewService`.

Inputs support `bool`, unsigned and signed integers from 8 to 256 bits, `address`, vectors, strings, explicit `MoveOption<T>`, typed `Object<T>` references, and supported concrete struct/enum values. Leading signer parameters become a required signer count, not payload arguments. Views support multiple returns and generated struct/enum models, with exact return counts and checked decoding. Struct fields preserve ABI order. Function values and unresolved generic value layouts fail with a diagnostic; a rejected module is not partially generated. See [the migration guide](docs/hardening-migration.md) for type mappings, dependency resolution, and the ABI visibility limitation for struct arguments.

## Release updates

Update `gradle/libs.versions.toml` to change the codegen, Kotlin, SDK, serialization, BCS, and Ktor versions. The build generates the runtime version constant used by both backends and the plugin from the `codegen` catalog value. Run the JVM and native consumer compilation checks before publishing; SDK and compiler changes can alter generated-source compatibility even when the emitted syntax is unchanged.

Published modules keep JVM and Klib ABI reference dumps under their `api/` directories. The root `check` task compares them with the current sources. Run `./gradlew updateKotlinAbi` when an intentional API change is ready for review, then inspect the dump diff and rerun `check`. These dumps make upgrades explicit; they do not require retaining old interfaces in this initial hard build.

Ksui is pinned to published `3.0.0` and Kaptos to `1.0.0`; neither requires a snapshot repository. The Sui runtime and combined consumer support JVM, Apple Silicon macOS, and iOS, with Intel macOS removed because Ksui 3.0.0 does not publish that target. The recorded hardening run also verified the published plugin and runtimes from an isolated Maven repository with a fresh Gradle user home. That consumer check uses a maintainer-local script; see [the execution report](docs/test-results/2026-09-30.md) for its results.
