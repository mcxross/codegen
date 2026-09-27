package xyz.mcxross.codegen.sui

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal data class SuiRenderConfig(
  val basePackage: String,
  val privateFunctions: PrivateFunctionMode,
)

@Serializable
public enum class PrivateFunctionMode {
  @SerialName("none") NONE,
  @SerialName("entry") ENTRY,
  @SerialName("all") ALL,
}

internal data class PackageConfig(
  val packageId: String,
  val path: String,
  val packageName: String? = null,
  val modules: List<String>? = null,
)
