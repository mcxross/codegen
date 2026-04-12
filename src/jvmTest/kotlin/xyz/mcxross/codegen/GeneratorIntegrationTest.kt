package xyz.mcxross.codegen

import java.nio.file.Files
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path.Companion.toPath

class GeneratorIntegrationTest {
  private val fileSystem = FileSystem.SYSTEM
  private val fixtureRoot = Path("test-fixtures/testpkg").toAbsolutePath().absolutePathString()

  @Test
  fun cliGeneratesRuntimeAndModuleFiles() {
    val tempRoot = Files.createTempDirectory("sui-kotlin-codegen")
    val outputDir = tempRoot.resolve("generated").toAbsolutePath().toString()
    val configPath = tempRoot.resolve("sui-codegen.json")

    Files.writeString(
      configPath,
      """
      {
        "outputDir": ${quote(outputDir)},
        "basePackage": "com.acme.generated",
        "prune": true,
        "privateFunctions": "entry",
        "packages": [
          {
            "package": "@test/testpkg",
            "path": ${quote(fixtureRoot)}
          }
        ]
      }
      """.trimIndent()
    )

    val exitCode = Cli(fileSystem).run(listOf("generate", "--config", configPath.toString()))
    assertEquals(0, exitCode)

    assertTrue(fileSystem.exists((outputDir + "/com/acme/generated/runtime/GeneratedRuntime.kt").toPath()))
    assertTrue(fileSystem.exists((outputDir + "/com/acme/generated/testpkg/Counter.kt").toPath()))
    assertTrue(fileSystem.exists((outputDir + "/com/acme/generated/testpkg/Registry.kt").toPath()))
  }

  @Test
  fun counterModuleIncludesExpectedWrappersAndFiltersPrivateFunctions() {
    val outputDir = runGenerator()
    val content =
      fileSystem.read((outputDir + "/com/acme/generated/testpkg/Counter.kt").toPath()) { readUtf8() }

    assertContains(content, """public object CounterModule {""")
    assertContains(
      content,
      """public fun create(dsl: PtbDsl, packageId: String = DEFAULT_PACKAGE): Argument.Result ="""
    )
    assertContains(
      content,
      """public fun valueWithClock(dsl: PtbDsl, counter: MoveInput<String>, packageId: String = DEFAULT_PACKAGE): Argument.Result ="""
    )
    assertContains(content, """MoveParameterSource.CLOCK""")
    assertContains(content, """public fun wrap(dsl: PtbDsl, typeArguments: List<String>, value: MoveInput<Any?>, packageId: String = DEFAULT_PACKAGE): Argument.Result =""")
    assertContains(content, """public fun reset(dsl: PtbDsl, counter: MoveInput<String>, packageId: String = DEFAULT_PACKAGE): Argument.Result =""")
    assertFalse(content.contains("""public fun destroy("""))
    assertFalse(content.contains("""clock: MoveInput"""))
  }

  @Test
  fun registryModuleEmitsEnumDescriptorsAndGenericHelpers() {
    val outputDir = runGenerator()
    val content =
      fileSystem.read((outputDir + "/com/acme/generated/testpkg/Registry.kt").toPath()) { readUtf8() }

    assertContains(content, """public val Status: MoveEnumDescriptor =""")
    assertContains(content, "MoveVariantDescriptor(name = \"Pending\"")
    assertContains(content, """public fun okResult(dsl: PtbDsl, typeArguments: List<String>, value: MoveInput<Any?>, packageId: String = DEFAULT_PACKAGE): Argument.Result =""")
    assertContains(content, """public fun migrate(dsl: PtbDsl, registry: MoveInput<String>, newCount: MoveInput<ULong>, packageId: String = DEFAULT_PACKAGE): Argument.Result =""")
    assertFalse(content.contains("""public fun adminDelete("""))
  }

  private fun runGenerator(): String {
    val tempRoot = Files.createTempDirectory("sui-kotlin-codegen")
    val outputDir = tempRoot.resolve("generated").toAbsolutePath().toString()
    Generator(fileSystem)
      .generate(
        CodegenConfig(
          outputDir = outputDir,
          basePackage = "com.acme.generated",
          packages = listOf(PackageConfig(packageId = "@test/testpkg", path = fixtureRoot)),
        )
      )
    return outputDir
  }
}
