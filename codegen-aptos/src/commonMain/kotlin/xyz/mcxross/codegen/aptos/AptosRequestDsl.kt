package xyz.mcxross.codegen.aptos

import xyz.mcxross.codegen.core.CodegenDsl
import xyz.mcxross.codegen.core.CodegenRequestBuilder

@CodegenDsl
public class AptosTargetBuilder {
  private var input: AptosInput? = null
  public var functions: Set<AptosFunctionKind>? = null

  public fun moduleAbi(path: String) {
    input = AptosInput("moduleAbi", path)
  }

  public fun moduleAbiDirectory(path: String) {
    input = AptosInput("moduleAbiDirectory", path)
  }

  public fun accountModules(address: String, network: String, url: String? = null) {
    input = AptosInput("accountModules", address = address, network = network, url = url)
  }

  public fun onChainModule(address: String, module: String, network: String, url: String? = null) {
    input =
      AptosInput(
        "onChainModule",
        address = address,
        module = module,
        network = network,
        url = url,
      )
  }

  internal fun build(): AptosTarget =
    AptosTarget(
      input = requireNotNull(input) { "Aptos input is required" },
      options = AptosOptions(functions),
    )
}

public fun CodegenRequestBuilder.aptos(name: String, block: AptosTargetBuilder.() -> Unit) {
  val target = AptosTargetBuilder().apply(block).build()
  updateBackend(AptosBackend) { previous ->
    val current = previous ?: AptosConfiguration(targets = emptyMap())
    require(name !in current.targets) { "Duplicate Aptos target: $name" }
    current.copy(targets = current.targets + (name to target))
  }
}
