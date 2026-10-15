package xyz.mcxross.codegen.sui

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import xyz.mcxross.codegen.core.BackendId
import xyz.mcxross.codegen.core.ChainBackend
import xyz.mcxross.codegen.core.CodegenVersion
import xyz.mcxross.codegen.core.Diagnostic
import xyz.mcxross.codegen.core.GeneratedFile
import xyz.mcxross.codegen.core.OutputRoot
import xyz.mcxross.codegen.core.PlanningContext
import xyz.mcxross.codegen.core.PlanningResult
import xyz.mcxross.codegen.core.RuntimeRequirement
import xyz.mcxross.codegen.core.SwiftPlanning
import xyz.mcxross.codegen.core.TargetName
import xyz.mcxross.codegen.core.TargetPlan
import xyz.mcxross.codegen.core.moduleObjectName
import xyz.mcxross.codegen.core.snakeToPascal
import xyz.mcxross.codegen.core.validateExplicitSwiftSymbol
import xyz.mcxross.codegen.core.validateExplicitSymbol

@Serializable
public enum class SuiDependencies {
  @SerialName("rootOnly") ROOT_ONLY,
  @SerialName("all") ALL,
}

@Serializable
public data class SuiOptions(
  public val privateFunctions: PrivateFunctionMode? = null,
  public val dependencies: SuiDependencies? = null,
)

@Serializable
public data class SuiInput(
  public val kind: String,
  public val path: String? = null,
  public val packageId: String? = null,
  public val network: String? = null,
  public val url: String? = null,
)

@Serializable
public data class SuiKotlinOptions(public val symbols: Map<String, String> = emptyMap())

@Serializable public data class SuiSwiftOptions(public val moduleName: String? = null)

@Serializable
public data class SuiTarget(
  public val input: SuiInput,
  public val packageId: String? = null,
  public val packageName: String? = null,
  public val modules: List<String>? = null,
  public val options: SuiOptions = SuiOptions(),
  public val kotlin: SuiKotlinOptions = SuiKotlinOptions(),
  public val swift: SuiSwiftOptions? = null,
)

@Serializable
public data class SuiConfiguration(
  public val options: SuiOptions = SuiOptions(),
  public val targets: Map<String, SuiTarget>,
)

public object SuiBackend : ChainBackend<SuiConfiguration> {
  override val id: BackendId = BackendId("sui")
  override val configurationSerializer: KSerializer<SuiConfiguration> =
    SuiConfiguration.serializer()

  override fun plan(configuration: SuiConfiguration, context: PlanningContext): PlanningResult {
    val targets = mutableListOf<TargetPlan>()
    val diagnostics = mutableListOf<Diagnostic>()
    for ((rawName, target) in configuration.targets.toList().sortedBy { it.first }) {
      val name =
        try {
          TargetName(rawName)
        } catch (error: IllegalArgumentException) {
          diagnostics +=
            Diagnostic(
              error.message ?: "Invalid target name",
              location = "chains.sui.targets.$rawName",
            )
          continue
        }
      val identity = "sui:$name"
      if (target.input.kind !in setOf("packageSummaries", "exportedSummaries", "onChainPackage")) {
        diagnostics += Diagnostic("Unknown Sui input kind: ${target.input.kind}", identity)
        continue
      }
      if (context.basePackage == null && target.swift == null) {
        diagnostics +=
          Diagnostic(
            "Nothing to generate for $identity: configure output.kotlin or add a swift block",
            identity,
          )
        continue
      }
      val inputPath = target.input.path?.let(context::resolve)
      val renderConfig =
        SuiRenderConfig(
          basePackage = context.basePackage?.let { "$it.sui.$name" },
          privateFunctions =
            target.options.privateFunctions
              ?: configuration.options.privateFunctions
              ?: PrivateFunctionMode.ENTRY,
        )
      val includeDependencies =
        (target.options.dependencies
          ?: configuration.options.dependencies
          ?: SuiDependencies.ROOT_ONLY) == SuiDependencies.ALL
      try {
        val packageId = target.input.packageId ?: target.packageId
        requireNotNull(packageId) { "Sui packageId is required" }
        require(
          target.input.packageId == null ||
            target.packageId == null ||
            target.input.packageId == target.packageId
        ) {
          "Sui input packageId conflicts with target packageId"
        }
        val resolved =
          if (target.input.kind == "onChainPackage") {
            require(inputPath == null) { "onChainPackage cannot have path" }
            require(!includeDependencies) {
              "onChainPackage supports dependencies=rootOnly; use exportedSummaries for dependency modules"
            }
            SuiNetworkDiscovery.resolve(
              context,
              packageId,
              target.input.network,
              target.input.url,
              target.packageName,
              target.modules,
            )
          } else {
            val path = requireNotNull(inputPath) { "${target.input.kind} requires path" }
            require(
              target.input.packageId == null &&
                target.input.network == null &&
                target.input.url == null
            ) {
              "Local Sui input cannot specify network fields"
            }
            val packageConfig =
              PackageConfig(packageId, path.toString(), target.packageName, target.modules)
            if (target.input.kind == "exportedSummaries") {
              require(context.fileSystem.exists(path / "root_package_metadata.json")) {
                "exportedSummaries requires root_package_metadata.json at $path"
              }
            }
            PackageDiscovery.resolve(context.fileSystem, packageConfig)
          }
        val selected = resolved.modules.filter { it.isMainPackage || includeDependencies }
        require(selected.any { it.isMainPackage }) {
          "No root-package Sui modules found for $packageId"
        }
        val kotlinPackage = renderConfig.basePackage
        require(kotlinPackage != null || target.kotlin.symbols.isEmpty()) {
          "kotlin.symbols for $identity requires output.kotlin"
        }
        val swift =
          target.swift?.let { options ->
            SwiftTarget(
              requireNotNull(context.swift) { "Swift output for $identity requires output.swift" },
              options.moduleName?.let(::validateExplicitSwiftSymbol)
                ?: "Sui${snakeToPascal(name.value)}",
            )
          }
        val files = mutableListOf<GeneratedFile>()
        val symbols = mutableSetOf<String>()
        val swiftSymbols = mutableSetOf<String>()
        val swiftNamespaces = mutableSetOf<String>()
        val usedOverrides = mutableSetOf<String>()
        for (module in selected) {
          val address =
            resolved.addressMappings[module.summary.id.address] ?: module.summary.id.address
          require(Regex("0x[0-9a-fA-F]+").matches(address)) {
            "Unresolved module address: $address"
          }
          val addressNamespace =
            "a${address.removePrefix("0x").trimStart('0').ifEmpty { "0" }.lowercase()}"
          val plan = SuiModulePlan(renderConfig, resolved, module)
          if (kotlinPackage != null) {
            val packageName =
              if (module.isMainPackage) kotlinPackage else "$kotlinPackage.deps.$addressNamespace"
            val sourceIdentity =
              "0x${address.removePrefix("0x").trimStart('0').ifEmpty { "0" }.lowercase()}::${module.moduleName}"
            val symbolOverride = target.kotlin.symbols[sourceIdentity]
            if (symbolOverride != null) usedOverrides += sourceIdentity
            val objectName =
              symbolOverride?.let(::validateExplicitSymbol) ?: moduleObjectName(module.moduleName)
            val fullSymbol = "$packageName.$objectName"
            require(symbols.add(fullSymbol.lowercase())) {
              "Sui module symbol collision: $fullSymbol"
            }
            val path = packageName.replace('.', '/') + "/${objectName.removeSuffix("Module")}.kt"
            files +=
              GeneratedFile(
                path,
                ModuleRenderer(plan, packageName, "xyz.mcxross.codegen.runtime.sui", objectName)
                  .render(),
              )
          }
          if (swift != null) {
            // Swift has no packages, so dependency modules are nested under their address.
            val namespace =
              if (module.isMainPackage) emptyList()
              else listOf("Deps", "A" + addressNamespace.removePrefix("a"))
            val enumName = moduleObjectName(module.moduleName)
            val swiftSymbol = (namespace + enumName).joinToString(".")
            require(swiftSymbols.add(swiftSymbol.lowercase())) {
              "Sui Swift module symbol collision: $swiftSymbol"
            }
            namespace.drop(1).forEach { swiftNamespaces += it }
            files +=
              GeneratedFile(
                "${swift.sources}/${namespace.joinToString("")}${enumName.removeSuffix("Module")}.swift",
                SwiftModuleRenderer(plan, enumName, namespace).render(),
                OutputRoot.SWIFT,
              )
          }
        }
        require(usedOverrides == target.kotlin.symbols.keys) {
          "Unknown Sui symbol override identities: ${target.kotlin.symbols.keys - usedOverrides}"
        }
        val runtimes = mutableListOf<RuntimeRequirement>()
        if (kotlinPackage != null) {
          runtimes += RuntimeRequirement("xyz.mcxross.codegen:runtime-sui", CodegenVersion.value)
        }
        if (swift != null) {
          val moduleName = swift.moduleName
          files +=
            GeneratedFile(
              "$moduleName/Package.swift",
              renderSwiftPackage(moduleName, swift.planning.runtimeDependency(id, name, moduleName)),
              OutputRoot.SWIFT,
            )
          if (swiftNamespaces.isNotEmpty()) {
            files +=
              GeneratedFile(
                "${swift.sources}/DependencyNamespaces.swift",
                renderSwiftNamespaces(swiftNamespaces),
                OutputRoot.SWIFT,
              )
          }
          runtimes += RuntimeRequirement("swiftpm:CodegenSuiRuntime", CodegenVersion.value)
        }
        targets += TargetPlan(id, name, files, runtimes)
      } catch (error: IllegalArgumentException) {
        diagnostics +=
          Diagnostic(
            error.message ?: "Invalid Sui input",
            identity,
            inputPath?.toString() ?: packageIdLocation(target),
          )
      } catch (error: IllegalStateException) {
        diagnostics +=
          Diagnostic(
            error.message ?: "Invalid Sui input",
            identity,
            inputPath?.toString() ?: packageIdLocation(target),
          )
      } catch (error: okio.IOException) {
        diagnostics +=
          Diagnostic(
            error.message ?: "Cannot read Sui input",
            identity,
            inputPath?.toString() ?: packageIdLocation(target),
          )
      }
    }
    return PlanningResult(targets, diagnostics)
  }
}

// SwiftPM identifies a local package by its directory, so the directory is the module name.
private class SwiftTarget(val planning: SwiftPlanning, val moduleName: String) {
  val sources: String = "$moduleName/Sources/$moduleName"
}

private fun packageIdLocation(target: SuiTarget): String? =
  target.input.packageId ?: target.packageId
