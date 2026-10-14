package xyz.mcxross.codegen.sui

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import xyz.mcxross.codegen.core.BackendId
import xyz.mcxross.codegen.core.ChainBackend
import xyz.mcxross.codegen.core.CodegenVersion
import xyz.mcxross.codegen.core.Diagnostic
import xyz.mcxross.codegen.core.GeneratedFile
import xyz.mcxross.codegen.core.PlanningContext
import xyz.mcxross.codegen.core.PlanningResult
import xyz.mcxross.codegen.core.RuntimeRequirement
import xyz.mcxross.codegen.core.TargetName
import xyz.mcxross.codegen.core.TargetPlan
import xyz.mcxross.codegen.core.moduleObjectName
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

@Serializable
public data class SuiTarget(
  public val input: SuiInput,
  public val packageId: String? = null,
  public val packageName: String? = null,
  public val modules: List<String>? = null,
  public val options: SuiOptions = SuiOptions(),
  public val kotlin: SuiKotlinOptions = SuiKotlinOptions(),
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
      val inputPath = target.input.path?.let(context::resolve)
      val renderConfig =
        SuiRenderConfig(
          basePackage = "${context.basePackage}.sui.$name",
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
        val files = mutableListOf<GeneratedFile>()
        val symbols = mutableSetOf<String>()
        val usedOverrides = mutableSetOf<String>()
        for (module in selected) {
          val address =
            resolved.addressMappings[module.summary.id.address] ?: module.summary.id.address
          require(Regex("0x[0-9a-fA-F]+").matches(address)) {
            "Unresolved module address: $address"
          }
          val addressNamespace =
            "a${address.removePrefix("0x").trimStart('0').ifEmpty { "0" }.lowercase()}"
          val packageName =
            if (module.isMainPackage) renderConfig.basePackage
            else "${renderConfig.basePackage}.deps.$addressNamespace"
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
              ModuleRenderer(
                  renderConfig,
                  resolved,
                  module,
                  packageName,
                  "xyz.mcxross.codegen.runtime.sui",
                  objectName,
                )
                .render(),
            )
        }
        require(usedOverrides == target.kotlin.symbols.keys) {
          "Unknown Sui symbol override identities: ${target.kotlin.symbols.keys - usedOverrides}"
        }
        targets +=
          TargetPlan(
            id,
            name,
            files,
            listOf(RuntimeRequirement("xyz.mcxross.codegen:runtime-sui", CodegenVersion.value)),
          )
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

private fun packageIdLocation(target: SuiTarget): String? =
  target.input.packageId ?: target.packageId
