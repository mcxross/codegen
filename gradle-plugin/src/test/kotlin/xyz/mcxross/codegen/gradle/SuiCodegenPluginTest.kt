package xyz.mcxross.codegen.gradle

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinMultiplatformPluginWrapper
import org.jetbrains.kotlin.gradle.plugin.KotlinPluginWrapper

class SuiCodegenPluginTest {
  @Test
  fun `jvm plugin wires generated sources into main`() {
    val project = ProjectBuilder.builder().withProjectDir(Files.createTempDirectory("jvm-codegen").toFile()).build()
    project.plugins.apply(KotlinPluginWrapper::class.java)
    project.plugins.apply(SuiCodegenPlugin::class.java)

    val extension = project.extensions.getByType(SuiCodegenExtension::class.java)
    configurePackage(extension, project)

    val task = project.tasks.named("generateSuiCodegen", GenerateSuiCodegenTask::class.java).get()
    val kotlin = project.extensions.getByType(KotlinJvmProjectExtension::class.java)
    val expectedOutput = project.layout.buildDirectory.dir("generated/source/suiCodegen/main/kotlin").get().asFile

    assertEquals(expectedOutput, task.outputDir.get().asFile)
    assertTrue(kotlin.sourceSets.getByName("main").kotlin.srcDirs.contains(expectedOutput))
    assertEquals("com.acme.generated", task.basePackage.get())
  }

  @Test
  fun `multiplatform plugin wires generated sources into commonMain`() {
    val project =
      ProjectBuilder.builder().withProjectDir(Files.createTempDirectory("kmp-codegen").toFile()).build()
    project.plugins.apply(KotlinMultiplatformPluginWrapper::class.java)
    project.plugins.apply(SuiCodegenPlugin::class.java)

    val extension = project.extensions.getByType(SuiCodegenExtension::class.java)
    configurePackage(extension, project)

    val task = project.tasks.named("generateSuiCodegen", GenerateSuiCodegenTask::class.java).get()
    val kotlin = project.extensions.getByType(KotlinMultiplatformExtension::class.java)
    val expectedOutput =
      project.layout.buildDirectory.dir("generated/source/suiCodegen/commonMain/kotlin").get().asFile

    assertEquals(expectedOutput, task.outputDir.get().asFile)
    assertTrue(kotlin.sourceSets.getByName("commonMain").kotlin.srcDirs.contains(expectedOutput))
  }

  @Test
  fun `task generates sources into the build directory`() {
    val project =
      ProjectBuilder.builder().withProjectDir(Files.createTempDirectory("task-codegen").toFile()).build()
    project.plugins.apply(KotlinPluginWrapper::class.java)
    project.plugins.apply(SuiCodegenPlugin::class.java)

    val extension = project.extensions.getByType(SuiCodegenExtension::class.java)
    configurePackage(extension, project)

    val task = project.tasks.named("generateSuiCodegen", GenerateSuiCodegenTask::class.java).get()
    task.generateSources()

    assertTrue(task.outputDir.file("com/acme/generated/runtime/GeneratedRuntime.kt").get().asFile.exists())
    assertTrue(task.outputDir.file("com/acme/generated/testpkg/Counter.kt").get().asFile.exists())
  }

  private fun configurePackage(
    extension: SuiCodegenExtension,
    project: org.gradle.api.Project,
  ) {
    extension.basePackage.set("com.acme.generated")
    extension.packageConfig("testpkg") { spec ->
      spec.packageId.set("@test/testpkg")
      spec.path.set(project.layout.dir(project.provider { fixtureRoot() }))
    }
  }

  private fun fixtureRoot(): File {
    val candidates =
      listOf(
        File("test-fixtures/testpkg"),
        File("../test-fixtures/testpkg"),
        File("../../test-fixtures/testpkg"),
      )

    return candidates.firstOrNull { it.exists() }?.canonicalFile
      ?: error("Could not locate test fixture")
  }
}
