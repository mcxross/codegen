package xyz.mcxross.codegen.sui

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

internal data class ResolvedPackage(
  val config: PackageConfig,
  val packageName: String,
  val summaryDir: Path,
  val mainPackageDir: String,
  val addressMappings: Map<String, String>,
  val modules: List<ModuleFile>,
)

internal data class ModuleFile(
  val packageDir: String,
  val isMainPackage: Boolean,
  val moduleName: String,
  val summary: ModuleSummary,
)

internal object PackageDiscovery {
  fun resolve(fileSystem: FileSystem, config: PackageConfig): ResolvedPackage {
    val packagePath = config.path.toPath(normalize = true)
    val localSummaryDir = packagePath / "package_summaries"
    val isOnChainSummary = fileSystem.exists(packagePath / "root_package_metadata.json")
    val summaryDir = if (isOnChainSummary) packagePath else localSummaryDir

    require(fileSystem.exists(summaryDir / "address_mapping.json")) {
        "Missing address_mapping.json under $summaryDir"
        }

    val addressMappings =
      json.decodeFromString<Map<String, String>>(fileSystem.read(summaryDir / "address_mapping.json") { readUtf8() })

    val rootPackageId =
      if (isOnChainSummary) {
        readRootPackageId(fileSystem, summaryDir)
        } else {
          null
          }

    val packageName =
      when {
        config.packageName != null -> config.packageName
        isOnChainSummary -> rootPackageId ?: config.packageId
        else -> readMovePackageName(fileSystem, packagePath)
        }

    val mainPackageDir = rootPackageId ?: packageName.lowercase()
    val packages =
      fileSystem
         .list(summaryDir)
         .filter { metadata -> fileSystem.metadata(metadata).isDirectory }
         .map { it.name }
         .filter { it !in setOf(".", "..") }
         .sorted()

    val moduleFilters = config.modules?.toSet()
    val modules =
      packages.flatMap { packageDir ->
        fileSystem
           .list(summaryDir / packageDir)
           .filter { path -> path.name.endsWith(".json") }
           .sortedBy { it.name }
           .mapNotNull { file ->
              val moduleName = file.name.removeSuffix(".json")
              if (moduleFilters != null && moduleName !in moduleFilters && packageDir == mainPackageDir) {
                null
                } else {
                  ModuleFile(
                      packageDir = packageDir,
                      isMainPackage = packageDir == mainPackageDir,
                      moduleName = moduleName,
                      summary = SummaryParser.parseModuleSummary(fileSystem.read(file) { readUtf8() }),
                      )
                  }
               }
           }

    return ResolvedPackage(
        config = config,
        packageName = packageName,
        summaryDir = summaryDir,
        mainPackageDir = mainPackageDir,
        addressMappings = addressMappings,
        modules = modules,
        )
      }

  private fun readMovePackageName(fileSystem: FileSystem, packagePath: Path): String {
    val moveTomlPath = packagePath / "Move.toml"
    require(fileSystem.exists(moveTomlPath)) { "Missing Move.toml under $packagePath" }

    val content = fileSystem.read(moveTomlPath) { readUtf8() }
    val packageBlock = Regex("""(?ms)^\[package]\s*(.*?)^\[""").find(content)?.groupValues?.get(1) ?: content
    val match = Regex("""(?m)^\s*name\s*=\s*"([^"]+)"""").find(packageBlock)
    return match?.groupValues?.get(1) ?: error("Could not determine Move package name from $moveTomlPath")
     }

  private fun readRootPackageId(fileSystem: FileSystem, summaryDir: Path): String? {
    val metadataPath = summaryDir / "root_package_metadata.json"
    if (!fileSystem.exists(metadataPath)) return null
    val jsonElement = json.parseToJsonElement(fileSystem.read(metadataPath) { readUtf8() })
    val root = jsonElement as? kotlinx.serialization.json.JsonObject ?: return null
    val value = root["root_package_id"] ?: return null
    return if (value is kotlinx.serialization.json.JsonPrimitive && value.isString) value.content else null
     }
}
