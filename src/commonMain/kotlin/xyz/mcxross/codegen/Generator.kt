package xyz.mcxross.codegen

import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM

class Generator(private val fileSystem: FileSystem = FileSystem.SYSTEM) {
  fun generate(config: CodegenConfig) {
    require(config.packages.isNotEmpty()) { "At least one package must be configured" }

    val outputRoot = config.outputDir.toPath(normalize = true)
    fileSystem.createDirectories(outputRoot)

    val runtimePath = outputRoot / packagePath(config.basePackage) / "runtime" / "GeneratedRuntime.kt"
    writeFile(runtimePath, RuntimeSupport.render("${config.basePackage}.runtime"))

    config.packages.forEach { packageConfig ->
      val resolvedPackage = PackageDiscovery.resolve(fileSystem, packageConfig)
      val generator = ModuleGenerator(config, resolvedPackage)
      generator.generate(outputRoot, fileSystem)
    }
  }

  private fun writeFile(path: Path, content: String) {
    fileSystem.createDirectories(path.parent ?: error("File must have a parent directory"))
    fileSystem.write(path) { writeUtf8(content) }
  }
}

private fun packagePath(basePackage: String): String =
  basePackage.split('.').filter { it.isNotBlank() }.joinToString("/") { sanitizePackageSegment(it) }
