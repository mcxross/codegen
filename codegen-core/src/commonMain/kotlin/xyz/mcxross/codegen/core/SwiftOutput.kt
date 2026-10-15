package xyz.mcxross.codegen.core

import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path

@Serializable
public data class SwiftRuntimeLocation(
  /** A local runtime package directory, relative to the configuration file. */
  public val path: String? = null,
  /** A remote runtime package repository; requires [version]. */
  public val url: String? = null,
  public val version: String? = null,
)

@Serializable public data class SwiftOutput(public val runtime: SwiftRuntimeLocation)

public data class SwiftPackageDependency(
  public val declaration: String,
  public val identity: String,
)

public class SwiftPlanning
internal constructor(
  private val outputDirectory: Path,
  private val runtimePath: Path?,
  private val runtimeIdentity: String,
  private val runtimeUrl: String?,
  private val runtimeVersion: String?,
) {
  /**
   * The dependency on the Swift runtime package from a package of [backendId]:[target], whose
   * manifest is at [packagePath] inside the target's `swift` folder.
   */
  public fun runtimeDependency(
    backendId: BackendId,
    target: TargetName,
    packagePath: String,
  ): SwiftPackageDependency {
    require(isSafeRelativePath(packagePath)) { "Unsafe Swift package path: $packagePath" }
    val declaration =
      if (runtimePath != null) {
        val packageDirectory =
          outputDirectory /
            backendSegment(backendId) /
            target.value /
            OutputRoot.SWIFT.directory /
            packagePath
        // A relative path keeps generated output portable unless it would climb to the root.
        val sharesAncestor =
          runtimePath.segments.firstOrNull() == packageDirectory.segments.firstOrNull()
        val path = if (sharesAncestor) runtimePath.relativeTo(packageDirectory) else runtimePath
        ".package(path: ${swiftQuote(path.toString())})"
      } else {
        ".package(url: ${swiftQuote(runtimeUrl!!)}, exact: ${swiftQuote(runtimeVersion!!)})"
      }
    return SwiftPackageDependency(declaration, runtimeIdentity)
  }

  internal companion object {
    fun resolve(
      output: SwiftOutput,
      outputDirectory: Path,
      fileSystem: FileSystem,
      resolve: (String) -> Path,
    ): SwiftPlanning {
      val runtime = output.runtime
      require((runtime.path == null) != (runtime.url == null)) {
        "output.swift.runtime requires exactly one of path or url"
      }
      if (runtime.path != null) {
        require(runtime.version == null) { "output.swift.runtime.version requires url" }
        val path = resolve(runtime.path)
        require(fileSystem.metadataOrNull(path)?.isDirectory == true) {
          "Swift runtime package directory does not exist: $path"
        }
        // Both sides are canonical so the relative path is valid through symlinked directories.
        val canonical = fileSystem.canonicalize(path)
        return SwiftPlanning(
          canonicalizeExisting(fileSystem, outputDirectory),
          canonical,
          canonical.name.lowercase(),
          null,
          null,
        )
      }
      val url = runtime.url!!
      require(Regex("(https://|file://)\\S+").matches(url)) {
        "output.swift.runtime.url must be an https or file URL: $url"
      }
      val version = requireNotNull(runtime.version) { "output.swift.runtime.url requires version" }
      require(Regex("[0-9]+\\.[0-9]+\\.[0-9]+([-+][0-9A-Za-z.-]+)?").matches(version)) {
        "output.swift.runtime.version must be a semantic version: $version"
      }
      val identity = url.trimEnd('/').substringAfterLast('/').removeSuffix(".git").lowercase()
      require(identity.isNotEmpty()) { "Cannot derive a package identity from $url" }
      return SwiftPlanning(outputDirectory.normalized(), null, identity, url, version)
    }
  }
}
