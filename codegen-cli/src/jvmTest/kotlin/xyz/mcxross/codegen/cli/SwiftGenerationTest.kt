package xyz.mcxross.codegen.cli

import java.nio.file.Files
import java.nio.file.Path as JavaPath
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.Path.Companion.toPath
import xyz.mcxross.codegen.aptos.AptosBackend
import xyz.mcxross.codegen.core.BackendId
import xyz.mcxross.codegen.core.BackendRegistry
import xyz.mcxross.codegen.core.CodeGenerator
import xyz.mcxross.codegen.core.RuntimeRequirement
import xyz.mcxross.codegen.core.TargetName
import xyz.mcxross.codegen.sui.SuiBackend

class SwiftGenerationTest {
  private val testPackage = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()

  private fun engine(): CodeGenerator =
    CodeGenerator(
      BackendRegistry().apply {
        register(SuiBackend)
        register(AptosBackend)
      }
    )

  private fun config(
    root: JavaPath,
    swiftOutput: String? = """{"runtime":{"path":"runtime"}}""",
    targetSwift: String? = "{}",
    aptos: String = "",
    kotlinOutput: Boolean = true,
    targetKotlin: String? = null,
  ): String {
    val output =
      listOfNotNull(
          """"directory":${q("$root/generated")}""",
          """"kotlin":{"basePackage":"com.acme.generated"}""".takeIf { kotlinOutput },
          swiftOutput?.let { """"swift":$it""" },
        )
        .joinToString(",")
    val target =
      listOfNotNull(
          """"input":{"kind":"packageSummaries","path":${q(testPackage.toString())}}""",
          """"packageId":"@test/testpkg"""",
          targetSwift?.let { """"swift":$it""" },
          targetKotlin?.let { """"kotlin":$it""" },
        )
        .joinToString(",")
    return """
      {"schemaVersion":1,"output":{$output},
       "chains":{"sui":{"options":{"privateFunctions":"entry"},"targets":{"counter":{$target}}}$aptos}}
    """
      .trimIndent()
  }

  private fun tempRootWithRuntime(): JavaPath =
    Files.createTempDirectory("swift-codegen").also { Files.createDirectory(it.resolve("runtime")) }

  @Test
  fun suiTargetWritesASwiftPackageBesideItsKotlinSources() {
    val root = tempRootWithRuntime()
    val report = engine().generate(config(root), root.toString().toPath())
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    assertEquals(
      listOf(
        RuntimeRequirement("xyz.mcxross.codegen:runtime-sui", "0.1.0"),
        RuntimeRequirement("swiftpm:CodegenSuiRuntime", "0.1.0"),
      ),
      report.targets.single().runtimes,
    )
    val target = root.resolve("generated/sui/counter")
    assertTrue(target.resolve("kotlin/com/acme/generated/sui/counter/Counter.kt").exists())
    val swift = target.resolve("swift/SuiCounter")

    val manifest = swift.resolve("Package.swift").readText()
    assertContains(manifest, "name: \"SuiCounter\"")
    // From swift/SuiCounter up to the configuration directory, then into the runtime package.
    assertContains(manifest, ".package(path: \"../../../../../runtime\")")
    assertContains(manifest, ".product(name: \"CodegenSuiRuntime\", package: \"runtime\")")

    val counter = swift.resolve("Sources/SuiCounter/Counter.swift").readText()
    assertContains(counter, "public enum CounterModule {")
    assertContains(counter, "public static let DEFAULT_PACKAGE = \"@test/testpkg\"")
    assertContains(counter, "values: CodegenSuiRuntime.MoveInput<[UInt64]>,")
    assertContains(counter, "    values: [UInt64],\n")
    assertContains(counter, "source: .clock")
    assertContains(counter, "newValue: UInt64?,")
    assertContains(counter, "values.map { CodegenSuiRuntime.MoveValue.vector(")
    assertFalse(counter.contains("public static func destroy("))
    val registry = swift.resolve("Sources/SuiCounter/Registry.swift").readText()
    assertContains(registry, "MoveVariantDescriptor(name: \"Pending\"")
    assertFalse(registry.contains("public static func adminDelete("))

    val owned = target.resolve(".codegen-manifest.json").readText()
    assertContains(owned, "swift/SuiCounter/Sources/SuiCounter/Counter.swift")
    assertContains(owned, "kotlin/com/acme/generated/sui/counter/Counter.kt")

    val cleaned =
      engine().clean(config(root), root.toString().toPath(), BackendId("sui"), TargetName("counter"))
    assertTrue(cleaned.removed && cleaned.diagnostics.isEmpty(), cleaned.toString())
    assertFalse(swift.resolve("Package.swift").exists())
    assertFalse(target.resolve("kotlin/com/acme/generated/sui/counter/Counter.kt").exists())
  }

  @Test
  fun remoteRuntimeAndModuleNameOverride() {
    val root = Files.createTempDirectory("swift-codegen-url")
    val report =
      engine()
        .generate(
          config(
            root,
            swiftOutput =
              """{"runtime":{"url":"https://github.com/mcxross/codegen.git","version":"0.1.0"}}""",
            targetSwift = """{"moduleName":"Counters"}""",
          ),
          root.toString().toPath(),
        )
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    val manifest = root.resolve("generated/sui/counter/swift/Counters/Package.swift").readText()
    assertContains(
      manifest,
      ".package(url: \"https://github.com/mcxross/codegen.git\", exact: \"0.1.0\")",
    )
    assertContains(manifest, ".product(name: \"CodegenSuiRuntime\", package: \"codegen\")")
    assertTrue(
      root.resolve("generated/sui/counter/swift/Counters/Sources/Counters/Counter.swift").exists()
    )
  }

  @Test
  fun disablingSwiftRemovesThePreviouslyOwnedPackage() {
    val root = tempRootWithRuntime()
    assertTrue(engine().generate(config(root), root.toString().toPath()).diagnostics.isEmpty())
    val withoutSwift = config(root, swiftOutput = null, targetSwift = null)
    val report = engine().generate(withoutSwift, root.toString().toPath())
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    assertFalse(root.resolve("generated/sui/counter/swift/SuiCounter/Package.swift").exists())
    assertTrue(
      root.resolve("generated/sui/counter/kotlin/com/acme/generated/sui/counter/Counter.kt").exists()
    )
  }

  @Test
  fun invalidSwiftConfigurationIsReportedBeforeWriting() {
    val root = tempRootWithRuntime()
    val aptosAbi = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val aptos =
      ""","aptos":{"targets":{"counter":{"input":{"kind":"moduleAbi","path":${q(aptosAbi.toString())}},"swift":{}}}}"""
    val cases =
      mapOf(
        config(root, swiftOutput = null) to "requires output.swift",
        config(root, aptos = aptos) to "Swift output is not supported for Aptos targets yet",
        config(root, swiftOutput = """{"runtime":{"path":"runtime","url":"https://x/y"}}""") to
          "exactly one of path or url",
        config(root, swiftOutput = """{"runtime":{"url":"https://example.com/codegen"}}""") to
          "requires version",
        config(root, swiftOutput = """{"runtime":{"path":"missing"}}""") to "does not exist",
        config(root, targetSwift = """{"moduleName":"1Counter"}""") to
          "Invalid Swift symbol override",
      )
    for ((configuration, message) in cases) {
      val report = engine().generate(configuration, root.toString().toPath())
      assertTrue(
        report.diagnostics.any { message in it.message },
        "Expected '$message' in ${report.diagnostics}",
      )
    }
    assertFalse(root.resolve("generated").exists())
  }

  @Test
  fun swiftOnlyOutputWritesNoKotlin() {
    val root = tempRootWithRuntime()
    val report = engine().generate(config(root, kotlinOutput = false), root.toString().toPath())
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    assertEquals(
      listOf(RuntimeRequirement("swiftpm:CodegenSuiRuntime", "0.1.0")),
      report.targets.single().runtimes,
    )
    val target = root.resolve("generated/sui/counter")
    assertTrue(target.resolve("swift/SuiCounter/Sources/SuiCounter/Counter.swift").exists())
    assertFalse(target.resolve("kotlin").exists())
  }

  @Test
  fun swiftOnlyOutputRejectsTargetsThatNeedKotlin() {
    val root = tempRootWithRuntime()
    val aptosAbi = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val aptos =
      ""","aptos":{"targets":{"counter":{"input":{"kind":"moduleAbi","path":${q(aptosAbi.toString())}}}}}"""
    val cases =
      mapOf(
        config(root, kotlinOutput = false, targetSwift = null) to "Nothing to generate for sui:counter",
        config(root, kotlinOutput = false, aptos = aptos) to "Aptos targets require output.kotlin",
        config(root, kotlinOutput = false, targetKotlin = """{"symbols":{"0x0::counter":"Counter"}}""") to
          "kotlin.symbols for sui:counter requires output.kotlin",
        config(root, kotlinOutput = false, swiftOutput = null) to
          "Configure output.kotlin, output.swift, or both",
      )
    for ((configuration, message) in cases) {
      val report = engine().generate(configuration, root.toString().toPath())
      assertTrue(
        report.diagnostics.any { message in it.message },
        "Expected '$message' in ${report.diagnostics}",
      )
    }
    assertFalse(root.resolve("generated").exists())
  }

  private fun q(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
