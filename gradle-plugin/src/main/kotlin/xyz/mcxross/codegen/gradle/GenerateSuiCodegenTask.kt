package xyz.mcxross.codegen.gradle

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import xyz.mcxross.codegen.CodegenConfig
import xyz.mcxross.codegen.Generator
import xyz.mcxross.codegen.PrivateFunctionMode

@CacheableTask
abstract class GenerateSuiCodegenTask : DefaultTask() {
   @get:Input
  abstract val basePackage: Property<String>

   @get:Input
  abstract val prune: Property<Boolean>

   @get:Input
  abstract val privateFunctions: Property<PrivateFunctionMode>

   @get:Input
  abstract val packages: ListProperty<TaskPackageConfig>

   @get:InputFiles
   @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val packageRoots: ConfigurableFileCollection

   @get:OutputDirectory
  abstract val outputDir: DirectoryProperty

   @get:Inject
  protected abstract val fileSystemOperations: FileSystemOperations

  init {
    group = "code generation"
    description = "Generates Kotlin clients from Sui Move package summaries."
     }

   @TaskAction
  fun generateSources() {
    val resolvedPackages = packages.get()
    require(resolvedPackages.isNotEmpty()) { "Configure at least one suiCodegen package" }

    val generatedDir = outputDir.get()
    fileSystemOperations.delete { spec -> spec.delete(generatedDir) }

    val config = CodegenConfig(
        outputDir = generatedDir.asFile.absolutePath,
        basePackage = basePackage.get(),
        prune = prune.get(),
        privateFunctions = privateFunctions.get(),
        packages = resolvedPackages.map(TaskPackageConfig::toPackageConfig),

        )

    logProgress("Starting code generation for ${resolvedPackages.size} package(s)")
    Generator().generate(config)
    logProgress("Code generation complete")
     }

  private fun logProgress(message: String) {
    logger.lifecycle(message)
     }
}
