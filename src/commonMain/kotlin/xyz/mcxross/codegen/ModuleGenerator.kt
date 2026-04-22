package xyz.mcxross.codegen

import okio.FileSystem
import okio.Path

class ModuleGenerator(
  private val config: CodegenConfig,
  private val resolvedPackage: ResolvedPackage,
) {
  fun generate(outputRoot: Path, fileSystem: FileSystem) {
    val selectedModules =
      resolvedPackage.modules.filter { module ->
        module.isMainPackage || !config.prune
       }

    selectedModules.forEach { module ->
      val packageName =
        buildString {
          append(config.basePackage)
          append('.')
          append(sanitizePackageSegment(resolvedPackage.packageName))
          if (!module.isMainPackage) {
            append(".deps.")
            append(sanitizePackageSegment(module.packageDir))
           }
          }

      val filePath =
        outputRoot /
          packageName.split('.').joinToString("/") { sanitizePackageSegment(it) } /
           "${snakeToPascal(module.moduleName)}.kt"

      fileSystem.createDirectories(filePath.parent ?: error("Missing parent for $filePath"))
      fileSystem.write(filePath) {
        writeUtf8(
          ModuleRenderer(
              config = config,
              resolvedPackage = resolvedPackage,
              module = module,
              packageName = packageName,
              runtimePackage = "${config.basePackage}.runtime",
             )
             .render()
         )
       }
      }
     }
    }
