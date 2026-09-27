package xyz.mcxross.codegen.sui

import xyz.mcxross.codegen.core.CodegenDsl
import xyz.mcxross.codegen.core.CodegenRequestBuilder

@CodegenDsl
public class SuiTargetBuilder {
  private var input: SuiInput? = null
  private var packageId: String? = null
  public var privateFunctions: PrivateFunctionMode? = null
  public var dependencies: SuiDependencies? = null

  public fun packageSummaries(path: String) { input = SuiInput("packageSummaries", path) }
  public fun exportedSummaries(path: String) { input = SuiInput("exportedSummaries", path) }
  public fun packageId(value: String) { packageId = value }

  internal fun build(): SuiTarget = SuiTarget(
    input = requireNotNull(input) { "Sui input is required" },
    packageId = requireNotNull(packageId) { "Sui packageId is required" },
    options = SuiOptions(privateFunctions, dependencies),
  )
}

public fun CodegenRequestBuilder.sui(name: String, block: SuiTargetBuilder.() -> Unit) {
  val target = SuiTargetBuilder().apply(block).build()
  updateBackend(SuiBackend) { previous ->
    val current = previous ?: SuiConfiguration(targets = emptyMap())
    require(name !in current.targets) { "Duplicate Sui target: $name" }
    current.copy(targets = current.targets + (name to target))
  }
}
