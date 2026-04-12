package xyz.mcxross.codegen.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

class SuiCodegenPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    val extension = project.extensions.create("suiCodegen", SuiCodegenExtension::class.java)
    val generateTask = registerGenerateTask(project, extension)

    var configured = false

    project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
      configured = true
      configureMultiplatform(project, extension, generateTask)
    }

    project.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
      if (!project.plugins.hasPlugin("org.jetbrains.kotlin.multiplatform")) {
        configured = true
        configureJvm(project, extension, generateTask)
      }
    }

    project.afterEvaluate {
      check(configured) {
        "The xyz.mcxross.codegen plugin requires org.jetbrains.kotlin.jvm or org.jetbrains.kotlin.multiplatform."
      }
    }
  }

  private fun registerGenerateTask(
    project: Project,
    extension: SuiCodegenExtension,
  ): TaskProvider<GenerateSuiCodegenTask> =
    project.tasks.register("generateSuiCodegen", GenerateSuiCodegenTask::class.java) { task ->
      task.basePackage.convention(extension.basePackage)
      task.prune.convention(extension.prune)
      task.privateFunctions.convention(extension.privateFunctions)
      task.packages.convention(
        project.providers.provider {
          extension.packages.toList().sortedBy { it.name }.map(SuiCodegenPackageSpec::toTaskPackageConfig)
        }
      )
      task.packageRoots.from(
        project.providers.provider { extension.packages.toList().map { it.path.asFile.get() } }
      )
    }

  private fun configureJvm(
    project: Project,
    extension: SuiCodegenExtension,
    generateTask: TaskProvider<GenerateSuiCodegenTask>,
  ) {
    generateTask.configure { task ->
      task.outputDir.convention(
        extension.outputDir.orElse(
          project.layout.buildDirectory.dir("generated/source/suiCodegen/main/kotlin")
        )
      )
    }

    val kotlinExtension = project.extensions.getByType(KotlinJvmProjectExtension::class.java)
    kotlinExtension.sourceSets.getByName("main").kotlin.srcDir(generateTask)
  }

  private fun configureMultiplatform(
    project: Project,
    extension: SuiCodegenExtension,
    generateTask: TaskProvider<GenerateSuiCodegenTask>,
  ) {
    generateTask.configure { task ->
      task.outputDir.convention(
        extension.outputDir.orElse(
          project.layout.buildDirectory.dir("generated/source/suiCodegen/commonMain/kotlin")
        )
      )
    }

    val kotlinExtension = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
    kotlinExtension.sourceSets.getByName("commonMain").kotlin.srcDir(generateTask)
  }
}
