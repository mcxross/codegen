import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class GenerateCodegenVersionTask : DefaultTask() {
  @get:Input abstract val codegenVersion: Property<String>
  @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

  @TaskAction
  fun generate() {
    val file = outputDirectory.file("xyz/mcxross/codegen/core/CodegenVersion.kt").get().asFile
    file.parentFile.mkdirs()
    file.writeText(
      "package xyz.mcxross.codegen.core\n\n" +
        "public object CodegenVersion {\n" +
        "  public const val value: String = \"${codegenVersion.get()}\"\n" +
        "}\n"
    )
  }
}
