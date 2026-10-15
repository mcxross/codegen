# Backend authoring

A backend owns its input format and chain semantics. The core engine owns configuration dispatch, target identity, generated path checks, and file replacement. Keep this boundary: `plan` reads declared inputs and returns source files; it does not write output.

For a network-backed input, read through `PlanningContext.remoteJson`. The CLI and Gradle frontend supply the multiplatform transport from `codegen-network`; tests can supply a small `RemoteJsonClient` fixture. Validate the network and address before making requests, check response identities before rendering, and report remote failures as diagnostics. A Gradle adapter for a remote input must disable up-to-date and build-cache reuse unless it first materializes a versioned local snapshot as an input file.

```kotlin
@Serializable
public data class ExampleConfiguration(val targets: Map<String, String>)

public object ExampleBackend : ChainBackend<ExampleConfiguration> {
  override val id: BackendId = BackendId("com.example.chain")
  override val configurationSerializer: KSerializer<ExampleConfiguration> = ExampleConfiguration.serializer()

  override fun plan(
    configuration: ExampleConfiguration,
    context: PlanningContext,
  ): PlanningResult {
    val basePackage =
      context.basePackage ?: return PlanningResult(diagnostics = listOf(Diagnostic("Configure output.kotlin")))
    return PlanningResult(configuration.targets.map { (rawName, source) ->
      val name = TargetName(rawName)
      val packageName = "$basePackage.example.$name"
      val symbol = validateExplicitSymbol(source)
      TargetPlan(
        id,
        name,
        listOf(GeneratedFile("${packageName.replace('.', '/')}/$symbol.kt", "package $packageName\npublic object $symbol {}\n")),
      )
    })
  }
}
```

Use a built-in ID only for the built-in backend; external IDs must be lowercase owner-qualified names. Expose a `KSerializer<C>` for the backend's typed configuration. `BackendRegistry` rejects duplicate IDs, and the engine rejects unknown IDs, duplicate target identities, unsafe paths, and case-folded filename collisions. A backend should still validate source identities, unsupported types, generated Kotlin symbols, and any chain-specific limits before it returns a plan. Attach input paths and target names to diagnostics.

Register the backend in a composition root:

```kotlin
val registry = BackendRegistry().apply { register(ExampleBackend) }
val report = CodeGenerator(registry).plan(configurationJson, baseDirectory)
```

The library can use `CodegenRequestBuilder.backend(ExampleBackend, configuration)`. Native CLI builds link their selected backend modules at build time; they do not load arbitrary backend classes at runtime. A backend may provide a `configurationSchema` fragment through its contract. The bundled JSON Schema documents the built-in Sui and Aptos fields.

For Gradle exposure, add a managed-property DSL adapter that serializes one target's immutable configuration into `GenerateCodegenTargetTask`, declares every semantic source file with relative path sensitivity, and gives that target an exclusive output directory. The current plugin composition module contains the Sui and Aptos adapters; adding a third Gradle backend requires an adapter there or a separate plugin. Keep discovery and rendering in the backend, so the Gradle adapter contains no chain-specific generation policy.

If generated source imports a compiled runtime, return its `RuntimeRequirement` and publish that runtime for the same consumer target matrix. Use `CodegenVersion.value` for the runtime artifact version. Add a generated consumer fixture that compiles on JVM and one supported Native target, plus a test that checks behavior the renderer could get wrong. [BackendRegistryTest.kt](../codegen-core/src/jvmTest/kotlin/xyz/mcxross/codegen/core/BackendRegistryTest.kt) exercises a non-Move backend without changing core or either built-in backend.

`PlanningContext.basePackage` is null when the configuration sets no `output.kotlin`; a Kotlin-only backend should report that rather than generate. A `GeneratedFile` goes in the target's `kotlin` folder unless its `root` says otherwise. To emit Swift, return files with `OutputRoot.SWIFT`, one package per target, in a directory named after the Swift module, because SwiftPM identifies a local package by its directory name. When the configuration sets `output.swift`, `PlanningContext.swift` gives the `.package(...)` dependency on the runtime for each target's `Package.swift`. Keep runtimes owned by codegen and depend only on an SDK's public API, so a backend can target an SDK that someone else maintains. The engine checks ownership and filename collisions across both folders.

The initial configuration schema is version 1. Change `CodegenSchema.currentVersion` only with a deliberate schema update and matching JSON Schema, examples, and validation tests. Keep backend option defaults explicit and treat a list override as replacement; implicit merging can silently change generated APIs during upgrades.
