**Multi-chain Kotlin codegen plan — Sui and Aptos first**

> Historical proposal. The implemented hard build starts at schema version 1 and has no legacy CLI, Gradle DSL, or compatibility facade. See the root README and `config/codegen.schema.json` for the current interface.

Proposal based on repository inspection and official documentation checked on 2026-09-27. All new configuration and API examples below are proposed interfaces, not existing functionality.

Build a small, chain-neutral generation engine with independently maintained Sui and Aptos backends. Represent architectural boundaries as Gradle subprojects with enforced dependency direction. Share Move syntax and source-writing utilities where their semantics agree; keep input formats, transaction rules, SDK bindings, and runtime support in modules owned by each chain. Adding another chain should require a backend, its runtime where needed, and distribution registration, without editing the engine or existing backends.

**1. Start from the actual separation points**

The repository has roughly 2,100 lines of Kotlin across the generator, CLI, Gradle plugin, and tests. Keep the initial refactor proportionate to that size.

| Current code | Finding | Planned change |
| --- | --- | --- |
| `src/commonMain/kotlin/xyz/mcxross/codegen/Config.kt` | Global settings mix output concerns with Sui-specific `privateFunctions` and package inputs. | Versioned common envelope; typed, namespaced backend configuration. |
| `Generator.kt` and `ModuleGenerator.kt` | Discovery, rendering, and file writes are coupled; runtime support is emitted once under the global base package. | Separate planning from writing; isolate generated output by target and compiled runtime support by chain. |
| `PackageDiscovery.kt` and `SummaryParser.kt` | Input discovery assumes Sui package summaries, address mappings, and Sui's JSON representation. | Keep these as Sui adapters; implement an Aptos ABI adapter. |
| `Model.kt` | Useful Move types already use sealed interfaces and data objects, but the summary model mirrors one input format. | Normalize verified shared semantics into a Move model; retain dialect metadata in each backend. |
| `ModuleRenderer.kt` and `RuntimeSupport.kt` | Hard-coded Ksui imports, PTB calls, `TxContext`, system objects, and object-ID argument handling. | Keep Sui behavior together; give Aptos separate call lowering, rendering, and encoding. |
| `Names.kt` | Sanitization can map distinct names to the same Kotlin identifier. | Allocate and validate symbols using their full source identity. |
| `GenerateSuiCodegenTask.kt` | One task deletes its entire output directory. Absolute source paths are also stored in ordinary task inputs. | One task per target, exclusive output ownership, relocatable file inputs. |
| Existing tests | Generated files are checked mostly with string assertions; plugin tests use `ProjectBuilder`. | Add generated-code compilation and actual TestKit builds. |

Preserve an easily missed distinction: the current `prune` option excludes dependency modules from generation. It does not clean stale output. Replace it with a clearly named Sui option such as `dependencies: "rootOnly"`, and implement stale-file cleanup separately.

**2. Represent the architecture as eight primary Gradle modules**

| Module | Responsibility |
| --- | --- |
| `:codegen-core` | Backend contract and registry, common configuration, diagnostics, names, source writer, generation plans, output ownership. No Move or SDK concepts. |
| `:codegen-move` | Shared Move type representation, ordered declarations, type substitution, parsing utilities, source identities. Depends on core only where diagnostics require it. |
| `:codegen-sui` | Sui configuration, summary discovery/parser, Sui semantics, Kotlin emission targeting the Sui runtime. Depends on core and Move. |
| `:codegen-aptos` | Aptos configuration, ABI discovery/parser, Aptos semantics, Kotlin emission targeting the Aptos runtime. Depends on core and Move. |
| `:runtime-sui` | Compiled Sui descriptors, inputs, argument encoding, and PTB integration. Depends on Ksui/BCS, never the generator. |
| `:runtime-aptos` | Compiled Aptos payload/view support, encoding/decoding, and Kaptos integration. Depends on Kaptos, never the generator. |
| `:codegen-cli` | Argument handling, config loading, diagnostics, built-in backend registration, JVM/native entry points. |
| `:gradle-plugin` | Lazy Gradle DSL, task inputs/outputs, backend registration, Kotlin source-set integration. |

The CLI and Gradle plugin are composition roots: they select which backends ship. Backends never depend on either frontend or on each other. Generator and runtime libraries remain Kotlin Multiplatform; Gradle APIs stay in the JVM plugin. A backend emits references to its runtime but does not need a production Gradle dependency on that runtime. Its generated-consumer test fixture supplies the runtime and SDK dependencies.

```mermaid
flowchart TD
    CLI[CLI] --> Core[codegen-core]
    Gradle[Gradle plugin] --> Core
    CLI --> Sui[codegen-sui]
    CLI --> Aptos[codegen-aptos]
    Gradle --> Sui
    Gradle --> Aptos
    Sui --> Core
    Aptos --> Core
    Sui --> Move[codegen-move]
    Aptos --> Move
    Move --> Core
    GeneratedSui[Generated Sui client] --> RuntimeSui[runtime-sui]
    RuntimeSui --> Ksui[Ksui / BCS]
    GeneratedAptos[Generated Aptos client] --> RuntimeAptos[runtime-aptos]
    RuntimeAptos --> Kaptos[Kaptos]
```

Every row is a real project with its own `build.gradle.kts`, source sets, tests, and public/internal boundary. The root becomes an aggregator, with a temporary compatibility facade if published consumers require it. Register the projects in `settings.gradle.kts`:

```kotlin
includeBuild("build-logic")

include(
    ":codegen-core",
    ":codegen-move",
    ":codegen-sui",
    ":codegen-aptos",
    ":runtime-sui",
    ":runtime-aptos",
    ":codegen-cli",
    ":gradle-plugin",
)
```

Place each project in the correspondingly named root directory, retaining the existing `gradle-plugin/` directory. Use an included `build-logic` build for small convention plugins covering KMP libraries, JVM Gradle plugins, publishing, and test defaults. Centralize versions in `gradle/libs.versions.toml`; import that catalog into build logic explicitly if needed. Avoid root `subprojects { ... }` configuration that makes module behavior depend on hidden global mutation.

For example, `:codegen-sui` exposes the core backend contract but keeps the shared Move implementation behind its own API:

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":codegen-core"))
            implementation(project(":codegen-move"))
        }
    }
}
```

Use `api` only where a public signature exposes a dependency's types. Keep parsers, lowering, and renderers `internal`. No project may reach into another project's source directory or share implementation through cross-project source sets. Add a build check for the permitted project dependency graph. Keep generator-only Move IR out of runtime dependencies so an application does not acquire discovery, filesystem, and planning code.

Move the code currently embedded in `RuntimeSupport.kt` into ordinary compiled sources in `:runtime-sui`, then implement the equivalent Aptos module. V2 clients import stable runtime namespaces `xyz.mcxross.codegen.runtime.sui` and `xyz.mcxross.codegen.runtime.aptos`. Target-specific generated helpers remain under the target namespace. Legacy generation may retain its existing emitted runtime during the deprecation window to preserve old generated type identities.

Publish runtime artifacts with the generator's version initially. A generation plan reports its required runtime artifact/version; the Gradle frontend wires that dependency into the selected source set, while CLI/library reports tell consumers what to add. Expose SDK dependencies with `api` when generated/public signatures use SDK types. Verify compatible runtime versions and the actual SDK platform intersection. This adds release coordination but makes runtime behavior directly compilable, testable, and reusable without duplicating a large generated support file.

Declare a consistent supported KMP target matrix in convention plugins rather than changing published library variants according to the build host. Keep executable linking/distribution host-aware in `:codegen-cli`, and validate/publish native variants on suitable CI hosts. A future independently distributed Gradle backend plugin can become its own project; the first two typed DSL adapters can remain in the existing plugin composition module. Do not create a Gradle project for every parser or utility class: separate independent dependencies, consumers, and responsibilities.

Use the existing multiplatform writer as the starting point. Add safe string/KDoc escaping and symbol references; do not make native CLI support depend on a JVM-only rendering implementation.

**3. Make extension points open and backend implementations typed**

A minimal backend contract is sufficient. The following sketch omits constructors and supporting value types:

```kotlin
public interface ChainBackend<C : Any> {
    public val id: BackendId
    public val configurationSerializer: KSerializer<C>

    public fun plan(
        configuration: C,
        context: PlanningContext,
    ): PlanningResult
}
```

`SuiBackend` uses `SuiConfiguration`; `AptosBackend` uses `AptosConfiguration`. Each configuration describes that chain's defaults and named targets. `PlanningContext` provides read-only input access and resolved common settings. `PlanningResult` contains diagnostics and, on success, relative generated files, required runtime artifacts, and symbol/ownership metadata. Backends cannot write output directly.

Use a regular interface for this public extension point. A sealed backend interface or central `enum class Chain` would require core changes for each additional backend. Sealed types remain appropriate for closed syntax and result models; Kotlin restricts direct sealed subclasses to the same package and module. [Kotlin sealed classes and interfaces](https://kotlinlang.org/docs/sealed-classes.html)

Register backends explicitly. At registration, capture the concrete configuration serializer and planner in one internal adapter; the heterogeneous registry can then decode and invoke each backend without exposing `Any`, casts, or stringly typed option maps to API users. The common JSON envelope may hold raw `JsonObject` values only until the selected backend decodes them. Reject duplicate backend IDs and unknown backends.

Reserve `sui` and `aptos` as built-in IDs. Require external IDs to use an owner namespace, for example `com.example.solana`. Name this concept `BackendId`, reserving network/chain identifiers for actual chain deployments. Native distributions statically link their selected backends; do not promise runtime discovery of arbitrary plugins in a native executable.

The execution pipeline becomes:

```text
decode -> validate -> discover/parse -> normalize -> chain-specific lowering
       -> render plan -> validate files/symbols -> write owned output
```

Expose both planning and generation in the library. CLI `validate` and `generate --dry-run` use the same planning path as real generation. Collect configuration/input diagnostics with target, file, and JSON/member location; return nonzero CLI status or a useful Gradle error before writing if planning fails. Do not wrap internal programming errors as ordinary user validation errors.

**4. Namespace configuration, generated APIs, and output ownership**

Use `codegen.json` with `schemaVersion: 2`. Common settings describe output; chain options belong to their backend; target names identify generation jobs independently of on-chain addresses.

```json
{
  "schemaVersion": 2,
  "output": {
    "directory": "./generated",
    "kotlin": { "basePackage": "com.acme.generated" }
  },
  "chains": {
    "sui": {
      "options": {
        "privateFunctions": "entry",
        "dependencies": "rootOnly"
      },
      "targets": {
        "counter": {
          "input": {
            "kind": "packageSummaries",
            "path": "./move/sui/counter"
          },
          "packageId": "@local-pkg/counter"
        }
      }
    },
    "aptos": {
      "options": { "functions": ["entry", "view"] },
      "targets": {
        "counter": {
          "input": {
            "kind": "moduleAbi",
            "path": "./abi/aptos/counter.json"
          }
        }
      }
    }
  }
}
```

For Sui, retain local package-summary discovery and add an explicit `exportedSummaries` input kind for the already-supported exported directory. For Aptos, accept a documented JSON module ABI shape, including the REST module response's `abi` wrapper; add `moduleAbiDirectory` for multiple modules at one publishing address. Read Aptos addresses from the ABI and reject mixed root addresses in one target. A raw `.mv` or binary script `.abi` file is not this JSON input format.

Define these rules before implementation:

- Options resolve as backend defaults, then chain options, then target options. Objects merge by documented fields; lists replace rather than concatenate. Input declarations have no implicit inheritance.
- Reject unknown config fields, unknown input kinds, unsupported schema versions, and conflicting definitions. Reject duplicate JSON object keys before decoding maps so repeated target names cannot silently replace earlier definitions. Keep configuration JSON strict even if a backend tolerates extra upstream ABI fields. Publish a JSON Schema for built-ins; external backends provide their schema fragments.
- JSON paths resolve relative to the config file. Gradle uses its file-property conventions relative to the project. The library takes an explicit base directory for relative paths.
- Target identity is `(backendId, targetName)`. Require target aliases to be lowercase Kotlin-safe identifiers, reject reserved aliases, and validate every derived task/path name. Do not silently normalize user aliases into collisions.
- Default generated packages are `<base>.<backend>.<target>`, with any generated support types under `.support`. Thus `com.acme.generated.sui.counter.CounterModule` and `com.acme.generated.aptos.counter.CounterModule` can coexist. Shared runtime declarations come from the chain's runtime artifact and are not emitted again per target.
- Within a target, source module identity includes its canonical address and module name. Dependency modules use an address-qualified `.deps` namespace. Reject unresolved identities and ambiguous name transformations with a suggested explicit name override.
- Keep generated symbol-name overrides under `target.kotlin`; key them by fully qualified source identity. Validate Kotlin keywords, reserved members, overload erasure, filename case-folding, and final fully qualified names. Never resolve collisions by overwriting an earlier file.
- In Gradle, default output is `build/generated/codegen/<sourceSet>/<backend>/<target>/kotlin`. The CLI uses `<output.directory>/<backend>/<target>/kotlin`. External backend IDs receive a deterministic validated path/package mapping.
- Each target owns its directory and a manifest listing generated files. Reject overlapping output roots, including ancestor/descendant overlaps and resolved symlink aliases. Stage successful generation, then replace owned files; remove stale files only from the previous manifest. Preserve unrelated files and reject conflicting unowned files.

Validate all configured namespace/root allocations even when executing one selected target. A failed plan leaves existing output intact. File replacement should be recoverable on write failure; do not claim a multi-directory transaction is atomic on every filesystem. Removed targets require explicit cleanup of their previous owned output.

**5. Offer the same concepts through the library, CLI, and Gradle**

The Gradle plugin ID is already chain-neutral: keep `xyz.mcxross.codegen`. Introduce `codegen` as the extension, with typed backend blocks:

```kotlin
codegen {
    basePackage.set("com.acme.generated")

    sui {
        target("counter") {
            input.packageSummaries(layout.projectDirectory.dir("move/sui/counter"))
            packageId.set("@local-pkg/counter")
            options.privateFunctions.set(PrivateFunctionMode.ENTRY)
        }
    }

    aptos {
        target("counter") {
            input.moduleAbi(layout.projectDirectory.file("abi/aptos/counter.json"))
            options.functions.set(setOf(AptosFunctionKind.ENTRY, AptosFunctionKind.VIEW))
        }
    }
}
```

Retain Gradle `Property`, `DirectoryProperty`, `RegularFileProperty`, named containers, and provider-based defaults. Give each target an optional `sourceSet`, defaulting to JVM `main` or KMP `commonMain`. Backend-specific DSL adapters translate to the same immutable configuration as JSON; they do not implement generation policy. Supply generic registration plus typed convenience extensions so future backend packages can contribute their own DSL without a central chain switch.

The library uses regular immutable configuration and a small `@DslMarker` builder, not Gradle property types:

```kotlin
val generator = CodeGenerator {
    backend(SuiBackend)
    backend(AptosBackend)
}

val request = codegenRequest {
    outputDirectory("generated")
    basePackage("com.acme.generated")
    sui("counter") {
        packageSummaries("move/sui/counter")
        packageId("@local-pkg/counter")
    }
    aptos("counter") {
        moduleAbi("abi/aptos/counter.json")
    }
}

val report = generator.generate(request, baseDirectory = projectDirectory)
```

CLI commands:

```text
codegen validate --config codegen.json
codegen generate --config codegen.json
codegen generate --config codegen.json --target aptos:counter
codegen generate --config codegen.json --dry-run
```

Register one cacheable task per target, such as `generateCodegenCommonMainSuiCounter` and `generateCodegenCommonMainAptosCounter`, plus aggregate task `generateCodegen`. Each task receives the resolved backend configuration for its own target only. This lets Gradle reuse and schedule independent targets without shared output writes. Use task providers for source-set wiring and Gradle plugin callbacks for integration; remove eager resolution and avoid `afterEvaluate` as the wiring mechanism.

Declare nested scalar options with `@Nested`/`@Input`, actual source files with relative path sensitivity, and each target directory with `@OutputDirectory`. Do not include absolute input paths inside scalar config snapshots, and do not fingerprint an entire Move build directory when only summaries and metadata are read. Record all semantic inputs; generated output must exclude timestamps and machine paths. [Gradle task input modeling](https://docs.gradle.org/current/userguide/incremental_build.html)

Use an explicit validated namespace allocation step before target writes. It must check cross-target conflicts without making unrelated ABI contents part of every target's cache key. A cold run may wait for preflight; repeated runs and unchanged target outputs should remain reusable.

**6. Share Move structure while preserving chain semantics**

Normalize declaration order, type parameters, constraints, references, module identities, and fields. Preserve ABI field/variant order; sorting declarations for deterministic presentation must not reorder serialization layout. Sui summary indexes and Aptos ABI array order are source-specific inputs to this normalization. Keep missing metadata distinguishable from an actual empty value.

Compose `SuiModule` and `AptosModule` around shared signatures rather than attaching arbitrary flags to every shared type. Sui call lowering handles object versus pure arguments, `TxContext`, system objects, and PTB result references. Aptos lowering distinguishes entry calls, view requests, transaction signers, and resource/type metadata.

The Aptos API models `is_entry` and `is_view` separately and represents parameter types without source parameter names. Generate stable fallback names such as `arg0`, allow scoped name overrides, and preserve separate eligibility rules for transaction and view wrappers. Do not infer direct transaction callability from public visibility. [Aptos ABI definitions](https://github.com/aptos-labs/aptos-core/blob/main/api/types/src/move_types.rs)

Prefer Ksui for Sui and Kaptos for Aptos. Kaptos documents a multiplatform API, which fits this repository's generated `commonMain` use case. Pin actual SDK versions and verify required APIs/platform artifacts in the first implementation step. [Kaptos](https://github.com/mcxross/kaptos)

Generated API intent:

| Chain | Generated operation | Execution semantics |
| --- | --- | --- |
| Sui | Typed module methods accepting `PtbDsl` and chain-specific inputs | Add a call to a PTB and return a composable result reference. |
| Aptos entry | Typed module methods constructing an entry-function payload | Build payload data; the caller supplies sender/signers, gas, signing, and submission through Kaptos. |
| Aptos view | Typed view request builders and a `suspend` execution adapter | Execute via the caller's client and decode documented result types. |

Exact Aptos SDK type names are an implementation checkpoint, not assumed in this plan. Keep generated helper types in the target's support namespace and reusable behavior in `:runtime-aptos`. Emit no Sui `MoveInput`/PTB types into Aptos output. Model signer count/order as transaction requirements rather than serializing `signer` as an address argument. For generics, require typed tags/codecs where the ABI alone cannot select an encoder; unsupported signatures produce a precise diagnostic rather than an `Any?` wrapper that fails later.

First Aptos release: offline JSON ABIs, module/type descriptors, supported entry payloads, and typed view requests/results. Establish and publish a supported-type matrix, including integer widths, vectors, options, addresses, supported structs, and generic handling. Unsupported newer dialect features fail explicitly. Network fetching, ABI export, resources/events convenience APIs, signing, and deployment automation are separate follow-ups. Generation itself should remain deterministic and offline; any future fetching should create a versioned local snapshot first.

**7. Adopt current Kotlin features where they improve the boundary**

Upgrade the compiler and serialization compiler plugin together from 2.3.0 to **2.4.20**, the current stable release listed in Kotlin's release history. Keep JVM 17 initially. Centralize dependency versions in a version catalog. Gradle 8.13 is within the documented KGP 2.4.20 build compatibility range, but that does not establish consumer compatibility for a plugin exposing newer Kotlin metadata. Establish the plugin's supported Gradle/Kotlin DSL matrix in step 1; update the wrapper/minimum Gradle version or deliberately lower the plugin-facing language/API baseline if required. [Kotlin releases](https://kotlinlang.org/docs/releases.html) · [KGP compatibility](https://kotlinlang.org/docs/gradle-configure-project.html)

- Use sealed interfaces and data objects for closed internal syntax, input variants, and planning outcomes; regular interfaces for extensibility.
- Use validated value classes for backend/target IDs and other commonly confused scalar identities. Keep platform/Java interoperability requirements in mind at public boundaries.
- Use immutable data classes internally and for serialized DTOs. Prefer controlled construction for evolving public request/result types: adding a field to a public data-class constructor can affect generated API compatibility.
- Use receiver builders plus `@DslMarker` for the library DSL. Gradle remains a lazy managed-property API. [Kotlin type-safe builders](https://kotlinlang.org/docs/type-safe-builders.html)
- Context parameters are stable since Kotlin 2.4. Use them selectively for internal rendering services when they remove repeated plumbing. Keep backend contracts, Gradle DSL calls, and default generated APIs explicit. Experimental context arguments/callable-reference behavior should not become a requirement. [Kotlin 2.4 language features](https://kotlinlang.org/docs/whatsnew24.html)
- Enable explicit API mode on published libraries, keep implementation helpers internal, and check ABI dumps in CI. Treat extension-contract evolution as a versioned API change. [Library compatibility guidance](https://kotlinlang.org/docs/api-guidelines-backward-compatibility.html) · [KGP ABI validation](https://kotlinlang.org/docs/gradle-binary-compatibility-validation.html)
- Use `suspend` for real asynchronous I/O, such as generated view execution. Keep offline generation synchronous initially; use Gradle target scheduling for concurrency before adding a coroutine scheduler to the engine.

Distinguish the compiler used to build the generator from the language level required by emitted Kotlin, the metadata/stdlib requirements of published runtimes, and Gradle's embedded Kotlin. Preserve the current generated-source baseline in legacy Sui mode. Set the initial v2 runtime/consumer Kotlin baseline to 2.4 and verify it with consumer compilation tests; simple emitted syntax alone does not make a newer Native runtime consumable by an older compiler. Verify plugin classloading/Kotlin DSL compatibility on the chosen Gradle versions before promising a support range. [Gradle's embedded Kotlin compatibility matrix](https://docs.gradle.org/current/userguide/compatibility.html)

**8. Implement as independently reviewable changes**

| Step | Work | Exit criterion |
| --- | --- | --- |
| 1. Establish baseline | Capture current Sui output; compile fixtures against pinned Ksui/BCS; verify Kaptos entry/view types and supported targets; upgrade Kotlin in a separate change; establish Gradle/Kotlin DSL compatibility. | Existing tests pass; generated Sui consumer compiles; recorded SDK/platform and Gradle support matrices. Existing generation defects are identified and fixed separately from structural moves. |
| 2. Extract Sui modules | Introduce core/Move/Sui/CLI Gradle projects and build conventions, explicit registry, compiled Sui runtime, and compatibility forwarding APIs. Move source-specific DTOs into Sui. | Dependency graph checks pass; existing Sui configuration produces unchanged public generated API; runtime tests, JVM tests, and native CLI smoke test pass. |
| 3. Add v2 configuration and safe planning | Typed backend decoding, strict schema, target namespaces, runtime imports/requirements, diagnostics, collision checks, manifests, and staged writes. | Two same-named targets can coexist; invalid input/collisions do not modify existing output; stale cleanup preserves unrelated files. |
| 4. Add Aptos modules | Offline ABI adapter, shared type normalization, Aptos lowering, compiled Kaptos runtime, payload/view generation, explicit unsupported-type errors. | Aptos output compiles on JVM and a supported Native consumer; independent encoding/view vectors match expected values. |
| 5. Generalize Gradle | New DSL, per-target tasks, source sets, preflight, lazy properties, relocatable inputs, aggregate tasks. | Real JVM/KMP TestKit builds pass with configuration cache, build cache, parallel execution, and both chains enabled. |
| 6. Publish migration and extension guidance | Config schema/examples, artifact coordinates, compatibility shims, CLI help, backend authoring guide. | Fresh examples work; a test-only non-Move backend integrates without engine/Sui/Aptos changes. |

Migration behavior must be explicit. Recognize the old unversioned Sui JSON shape and `sui-codegen.json` filename, and preserve its generated package/API layout during a documented deprecation window. New configurations use v2 namespaces. Keep `suiCodegen` and `generateSuiCodegen` as legacy frontend adapters for that window; reject mixed legacy/new configuration in one project rather than guessing precedence. If both default filenames exist, require `--config`.

Introduce chain-neutral Maven artifacts while retaining the documented Sui coordinates through forwarding compatibility artifacts where consumers need them. Preserve the existing plugin ID. Real forwarding classes/functions are required for binary compatibility; Kotlin type aliases alone do not retain old JVM class names. A temporary compatibility module/root facade may supplement the eight primary modules. Do not remove old APIs until the migration release policy is documented.

**9. Verify the architecture through behavior**

Move parser/model tests into `commonTest` where possible and retain JVM TestKit/consumer tests for platform integration. The important acceptance cases are:

- **Semantics:** Sui PTB composition and automatic parameters remain correct; Aptos entry/view eligibility, signer requirements, generic substitution, return decoding, and integer/BCS boundaries are independently checked. Use known protocol/SDK vectors, not output generated by the same implementation under test.
- **Compilation:** compile emitted Sui and Aptos code separately and together against pinned SDKs on JVM and a supported Native consumer. Exercise escaped strings/KDoc, reserved names, repeated module names, and overload erasure.
- **Isolation:** same target/module names across chains work; same-module names at different addresses retain identity; normalized symbol/path/task collisions fail before writes; one target cannot delete another target's files.
- **Failure and reproducibility:** malformed/unsupported ABI, unknown config keys, missing dependencies, duplicate IDs, removed modules, unowned files, interrupted writes, stable output ordering, and generation from a different working directory.
- **Gradle behavior:** first run succeeds, unchanged run is up-to-date, configuration cache is reused, a relocated checkout can reuse build-cache results, changing one target only regenerates that target, and parallel tasks use disjoint directories. Test Kotlin JVM and KMP plugin application order and source-set overrides.
- **Extensibility:** register a small test backend whose input is not Move, with its own configuration and output. Its integration must not add chain branches to the core or require Sui/Aptos edits.

The principal release gate is one project generating and compiling both chains, with independent target caching and preserved legacy Sui behavior. Start by extracting Sui unchanged; use Aptos to demonstrate which abstractions are actually shared before freezing the extension API.

Planning validation: source and existing tests were inspected; Kotlin, Gradle, and Aptos/Kaptos documentation was checked. Build/test commands were not run for this documentation-only proposal. SDK versions and generated consumer compilation are explicit implementation checkpoints.
