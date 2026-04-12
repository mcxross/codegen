package xyz.mcxross.codegen

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CodegenConfig(
  val outputDir: String = "./generated",
  val basePackage: String = "generated.sui",
  val prune: Boolean = true,
  val privateFunctions: PrivateFunctionMode = PrivateFunctionMode.ENTRY,
  val packages: List<PackageConfig> = emptyList(),
)

@Serializable
enum class PrivateFunctionMode {
  @SerialName("none") NONE,
  @SerialName("entry") ENTRY,
  @SerialName("all") ALL,
}

@Serializable
data class PackageConfig(
  @SerialName("package") val packageId: String,
  val path: String,
  val packageName: String? = null,
  val modules: List<String>? = null,
)
