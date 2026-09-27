package xyz.mcxross.codegen.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import xyz.mcxross.codegen.aptos.AptosOptions
import xyz.mcxross.codegen.core.CodegenVersion
import xyz.mcxross.codegen.sui.SuiOptions

class CodegenPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    val codegen = project.extensions.create("codegen", CodegenExtension::class.java)
    codegen.basePackage.convention("generated")
    val aggregate = project.tasks.register("generateCodegen") {
      it.group = "code generation"
      it.description = "Generates configured Sui and Aptos clients."
    }
    val preflight = project.tasks.register("validateCodegenOutputs", ValidateCodegenOutputsTask::class.java) {
      it.group = "code generation"
      it.description = "Validates that codegen targets have exclusive output roots."
      it.roots.convention(emptyMap())
    }
    val registered = mutableSetOf<String>()
    codegen.sui.onConfigured { target ->
      if (registered.add("sui:${target.name}")) {
        val task = registerSuiTarget(project, codegen, target)
        val outputBase = project.layout.buildDirectory
        val targetName = target.name
        preflight.configure { check ->
          check.roots.put("sui:$targetName", target.sourceSet.flatMap { sourceSet ->
            outputBase.dir("generated/codegen/$sourceSet/sui/$targetName")
          }.map { it.asFile.absolutePath })
        }
        task.configure { it.dependsOn(preflight) }
        aggregate.configure { it.dependsOn(task) }
        wireTarget(project, target.sourceSet, task, "runtime-sui")
      }
    }
    codegen.aptos.onConfigured { target ->
      if (registered.add("aptos:${target.name}")) {
        val task = registerAptosTarget(project, codegen, target)
        val outputBase = project.layout.buildDirectory
        val targetName = target.name
        preflight.configure { check ->
          check.roots.put("aptos:$targetName", target.sourceSet.flatMap { sourceSet ->
            outputBase.dir("generated/codegen/$sourceSet/aptos/$targetName")
          }.map { it.asFile.absolutePath })
        }
        task.configure { it.dependsOn(preflight) }
        aggregate.configure { it.dependsOn(task) }
        wireTarget(project, target.sourceSet, task, "runtime-aptos")
      }
    }
  }

  private fun registerSuiTarget(project: Project, extension: CodegenExtension, target: SuiTargetSpec): TaskProvider<GenerateCodegenTargetTask> {
    target.sourceSet.convention(project.provider { if (project.plugins.hasPlugin("org.jetbrains.kotlin.multiplatform")) "commonMain" else "main" })
    val suffix = target.name.split('_').joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
    return project.tasks.register("generateCodegenSui$suffix", GenerateCodegenTargetTask::class.java) { task ->
      task.backendId.set("sui")
      task.targetName.set(target.name)
      task.basePackage.set(extension.basePackage)
      task.inputKind.set(target.input.kind)
      task.packageId.set(target.packageId)
      task.optionsJson.set(project.provider { Json.encodeToString(SuiOptions(target.options.privateFunctions.orNull ?: extension.sui.options.privateFunctions.orNull, target.options.dependencies.orNull ?: extension.sui.options.dependencies.orNull)) })
      task.packageName.set(target.packageName)
      task.modules.set(target.modules)
      task.symbols.set(target.symbols.orElse(emptyMap()))
      task.inputPath.set(target.input.directory.map { it.asFile.absolutePath })
      task.baseDirectory.set(project.layout.projectDirectory)
      task.semanticInputs.from(target.input.directory.map { dir -> project.fileTree(dir.asFile) { it.include("**/*.json", "Move.toml") } })
      task.outputRoot.set(project.layout.buildDirectory.dir(target.sourceSet.map { "generated/codegen/$it/sui/${target.name}" }))
    }
  }

  private fun registerAptosTarget(project: Project, extension: CodegenExtension, target: AptosTargetSpec): TaskProvider<GenerateCodegenTargetTask> {
    target.sourceSet.convention(project.provider { if (project.plugins.hasPlugin("org.jetbrains.kotlin.multiplatform")) "commonMain" else "main" })
    val suffix = target.name.split('_').joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
    return project.tasks.register("generateCodegenAptos$suffix", GenerateCodegenTargetTask::class.java) { task ->
      task.backendId.set("aptos")
      task.targetName.set(target.name)
      task.basePackage.set(extension.basePackage)
      task.inputKind.set(target.input.kind)
      task.packageId.set("")
      task.optionsJson.set(project.provider { Json.encodeToString(AptosOptions(target.options.functions.orNull ?: extension.aptos.options.functions.orNull)) })
      task.symbols.set(target.symbols.orElse(emptyMap()))
      task.inputPath.set(project.provider { if (target.input.kind.get() == "moduleAbi") target.input.file.get().asFile.absolutePath else target.input.directory.get().asFile.absolutePath })
      task.baseDirectory.set(project.layout.projectDirectory)
      task.semanticInputs.from(project.provider { if (target.input.kind.get() == "moduleAbi") target.input.file.get().asFile else project.fileTree(target.input.directory.get().asFile) { it.include("*.json") } })
      task.outputRoot.set(project.layout.buildDirectory.dir(target.sourceSet.map { "generated/codegen/$it/aptos/${target.name}" }))
    }
  }

  private fun wireTarget(project: Project, sourceSet: org.gradle.api.provider.Property<String>, task: TaskProvider<GenerateCodegenTargetTask>, runtime: String) {
    project.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
      val selected = sourceSet.get()
      project.extensions.getByType(KotlinJvmProjectExtension::class.java).sourceSets.getByName(selected).kotlin.srcDir(task)
      project.dependencies.add("implementation", "xyz.mcxross.codegen:$runtime:${CodegenVersion.value}")
    }
    project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
      val selected = sourceSet.get()
      project.extensions.getByType(KotlinMultiplatformExtension::class.java).sourceSets.getByName(selected).kotlin.srcDir(task)
      project.dependencies.add("${selected}Implementation", "xyz.mcxross.codegen:$runtime:${CodegenVersion.value}")
    }
  }

}
