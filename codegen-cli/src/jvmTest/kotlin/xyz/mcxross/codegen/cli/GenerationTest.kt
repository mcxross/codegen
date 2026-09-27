package xyz.mcxross.codegen.cli

import java.nio.file.Files
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path.Companion.toPath
import xyz.mcxross.codegen.aptos.AptosBackend
import xyz.mcxross.codegen.core.BackendRegistry
import xyz.mcxross.codegen.core.BackendId
import xyz.mcxross.codegen.core.CodeGenerator
import xyz.mcxross.codegen.core.TargetName
import xyz.mcxross.codegen.sui.SuiBackend

class GenerationTest {
  private fun engine(): CodeGenerator = CodeGenerator(BackendRegistry().apply { register(SuiBackend); register(AptosBackend) })

  @Test
  fun sameNamedSuiAndAptosTargetsCoexist() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val aptos = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val config = config(root.toString(), sui.toString(), aptos.toString())
    val report = engine().generate(config, root.toString().toPath())
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    assertEquals(2, report.targets.size)
    val suiFile = root.resolve("generated/sui/counter/kotlin/com/acme/generated/sui/counter/Counter.kt")
    val aptosFile = root.resolve("generated/aptos/counter/kotlin/com/acme/generated/aptos/counter/Counter.kt")
    assertTrue(Files.exists(suiFile))
    assertTrue(Files.exists(aptosFile))
    assertContains(suiFile.readText(), "xyz.mcxross.codegen.runtime.sui.MoveInput")
    assertContains(suiFile.readText(), "MoveParameterSource.CLOCK")
    assertContains(suiFile.readText(), "public fun wrap(dsl: PtbDsl, typeArguments: List<String>")
    assertFalse(suiFile.readText().contains("public fun destroy("))
    val registryFile = root.resolve("generated/sui/counter/kotlin/com/acme/generated/sui/counter/Registry.kt")
    assertContains(registryFile.readText(), "MoveVariantDescriptor(name = \"Pending\"")
    assertFalse(registryFile.readText().contains("public fun adminDelete("))
    assertContains(aptosFile.readText(), "ViewRequest<ULong>")
    assertFalse(aptosFile.readText().contains("PtbDsl"))
  }

  @Test
  fun onlyInitialSchemaVersionIsAccepted() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val aptos = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val newer = config(root.toString(), sui.toString(), aptos.toString())
      .replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")
    assertTrue(engine().plan(newer, root.toString().toPath()).diagnostics.any { it.message.contains("Unsupported schemaVersion") })
  }

  @Test
  fun unsupportedAptosSignatureFailsBeforeWriting() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val unsupported = root.resolve("unsupported.json")
    Files.writeString(unsupported, """
      {
        "address": "0x42",
        "name": "counter",
        "exposed_functions": [{
          "name": "signed_value",
          "visibility": "public",
          "is_entry": true,
          "generic_type_params": [],
          "params": ["i64"],
          "return": []
        }]
      }
    """.trimIndent())
    val result = engine().generate(config(root.toString(), sui.toString(), unsupported.toString()), root.toString().toPath())
    assertTrue(result.diagnostics.any { it.target == "aptos:counter" && it.message.contains("Unsupported Aptos") })
    assertFalse(Files.exists(root.resolve("generated/sui")))
    assertFalse(Files.exists(root.resolve("generated/aptos")))
  }

  @Test
  fun failedPlanPreservesExistingOutputAndRejectsDuplicateKeys() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val aptos = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val valid = config(root.toString(), sui.toString(), aptos.toString())
    val report = engine().generate(valid, root.toString().toPath())
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    val file = root.resolve("generated/aptos/counter/kotlin/com/acme/generated/aptos/counter/Counter.kt")
    val before = file.readText()
    val invalid = valid.replace("\"counter\": { \"input\"", "\"counter\": { \"input\"")
      .replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"schemaVersion\": 1")
    assertTrue(engine().generate(invalid, root.toString().toPath()).diagnostics.isNotEmpty())
    assertEquals(before, file.readText())
  }

  @Test
  fun selectedTargetGeneratesOnlyItsOwnedDirectory() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val aptos = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val report = engine().generate(config(root.toString(), sui.toString(), aptos.toString()), root.toString().toPath(), "aptos:counter")
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    assertEquals(1, report.targets.size)
    assertFalse(Files.exists(root.resolve("generated/sui")))
    assertTrue(Files.exists(root.resolve("generated/aptos/counter/.codegen-manifest.json")))
  }

  @Test
  fun outputConflictPreflightPreservesEarlierTarget() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val aptos = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val configuration = config(root.toString(), sui.toString(), aptos.toString())
    assertTrue(engine().generate(configuration, root.toString().toPath()).diagnostics.isEmpty())
    val suiOutput = root.resolve("generated/sui/counter/kotlin/com/acme/generated/sui/counter/Counter.kt")
    Files.writeString(suiOutput, "keep this content")
    Files.delete(root.resolve("generated/aptos/counter/.codegen-manifest.json"))
    assertTrue(engine().generate(configuration, root.toString().toPath()).diagnostics.isNotEmpty())
    assertEquals("keep this content", suiOutput.readText())
  }

  @Test
  fun aptosModuleOverrideUsesQualifiedIdentityAndRejectsKeywords() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val aptos = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    val base = config(root.toString(), sui.toString(), aptos.toString())
    val configured = base.replace(
      "\"kind\": \"moduleAbi\", \"path\": ${q(aptos.toString())} } }",
      "\"kind\": \"moduleAbi\", \"path\": ${q(aptos.toString())} } , \"kotlin\": { \"symbols\": { \"0x42::counter\": \"CounterClient\" } } }",
    )
    val report = engine().generate(configured, root.toString().toPath(), "aptos:counter")
    assertTrue(report.diagnostics.isEmpty(), report.diagnostics.toString())
    val output = root.resolve("generated/aptos/counter/kotlin/com/acme/generated/aptos/counter/CounterClient.kt")
    assertContains(output.readText(), "public object CounterClient")
    val invalid = configured.replace("CounterClient", "class")
    assertTrue(engine().plan(invalid, root.toString().toPath()).diagnostics.isNotEmpty())
  }

  @Test
  fun cleanRemovedTargetKeepsUnrelatedFiles() {
    val root = Files.createTempDirectory("multi-chain-codegen")
    val sui = Path("../test-fixtures/testpkg").toAbsolutePath().normalize()
    val aptos = Path("../test-fixtures/aptos/counter.json").toAbsolutePath().normalize()
    assertTrue(engine().generate(config(root.toString(), sui.toString(), aptos.toString()), root.toString().toPath()).diagnostics.isEmpty())
    val targetRoot = root.resolve("generated/aptos/counter")
    val unrelated = targetRoot.resolve("kotlin/Keep.kt")
    Files.writeString(unrelated, "unrelated")
    val withoutTargets = """
      {"schemaVersion":1,"output":{"directory":${q("$root/generated")},"kotlin":{"basePackage":"com.acme.generated"}},"chains":{}}
    """.trimIndent()
    val cleaned = engine().clean(withoutTargets, root.toString().toPath(), BackendId("aptos"), TargetName("counter"))
    assertTrue(cleaned.diagnostics.isEmpty(), cleaned.diagnostics.toString())
    assertTrue(cleaned.removed)
    assertFalse(Files.exists(targetRoot.resolve(".codegen-manifest.json")))
    assertTrue(unrelated.readText() == "unrelated")
    assertTrue(Files.exists(root.resolve("generated/sui/counter/.codegen-manifest.json")))
  }

  private fun config(output: String, sui: String, aptos: String): String = """
    {
      "schemaVersion": 1,
      "output": { "directory": ${q("$output/generated")}, "kotlin": { "basePackage": "com.acme.generated" } },
      "chains": {
        "sui": { "targets": { "counter": { "input": { "kind": "packageSummaries", "path": ${q(sui)} }, "packageId": "@test/testpkg" } } },
        "aptos": { "targets": { "counter": { "input": { "kind": "moduleAbi", "path": ${q(aptos)} } } } }
      }
    }
  """.trimIndent()

  private fun q(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
