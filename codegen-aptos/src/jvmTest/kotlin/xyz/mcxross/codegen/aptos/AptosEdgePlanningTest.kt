package xyz.mcxross.codegen.aptos

import java.nio.file.Files
import kotlin.test.*
import kotlinx.serialization.json.*
import okio.Path.Companion.toPath
import xyz.mcxross.codegen.core.*

class AptosEdgePlanningTest {
  @Test
  fun invalidSignerPlacementAndUnsupportedShapesProduceDiagnostics() {
    val cases =
      listOf(
        Triple(listOf("u64", "&signer"), emptyList(), "Signer must precede"),
        Triple(listOf("&signer"), listOf("u64"), "cannot require signers"),
        Triple(listOf("&u64"), emptyList(), "Unsupported Aptos argument type"),
        Triple(listOf("vector<T0>"), emptyList(), "Unsupported Aptos argument type"),
        Triple(
          listOf("0x1::option::Option<u64,u8>"),
          emptyList(),
          "Invalid Aptos standard type arity",
        ),
      )
    for ((params, returns, message) in cases) {
      val abi = abi("example", params, returns)
      val root = Files.createTempDirectory("aptos-edge")
      val file = root.resolve("abi.json").toFile().apply { writeText(abi) }
      val config =
        """{"schemaVersion":1,"output":{"directory":"generated","kotlin":{"basePackage":"edge"}},"chains":{"aptos":{"targets":{"test":{"input":{"kind":"moduleAbi","path":${JsonPrimitive(file.absolutePath)}}}}}}} """
      val result =
        CodeGenerator(BackendRegistry().apply { register(AptosBackend) })
          .generate(config, root.toString().toPath())
      assertTrue(
        result.diagnostics.any { message in it.message && it.target == "aptos:test" },
        result.toString(),
      )
      assertFalse(root.resolve("generated").toFile().exists())
    }
  }

  @Test
  fun networkModuleIdentityMustMatchEvenAtTheCorrectAddress() {
    val remote =
      object : RemoteJsonClient {
        override fun get(url: String) =
          RemoteJsonResponse(abi("wrong_module", emptyList(), emptyList()))

        override fun post(url: String, body: String): String = error("Unexpected POST")
      }
    val config =
      """{"schemaVersion":1,"output":{"kotlin":{"basePackage":"edge"}},"chains":{"aptos":{"targets":{"test":{"input":{"kind":"onChainModule","address":"0x42","module":"expected_module","network":"testnet"}}}}}}"""
    val result =
      CodeGenerator(BackendRegistry().apply { register(AptosBackend) }, remoteJson = remote)
        .plan(config, ".".toPath())
    assertTrue(
      result.diagnostics.any { "differs from requested expected_module" in it.message },
      result.toString(),
    )
  }

  @Test
  fun enumVariantsMustBePresentUniqueAndSeparateFromStructFields() {
    val variants = """[{"name":"V1","fields":[]},{"name":"V1","fields":[]}]"""
    for (struct in
      listOf(
        """{"name":"Event","is_enum":true,"variants":[]}""",
        """{"name":"Event","is_enum":true,"variants":$variants}""",
        """{"name":"Event","variants":[{"name":"V1"}]}""",
      )) {
      val root = Files.createTempDirectory("aptos-enum")
      val file =
        root.resolve("abi.json").toFile().apply {
          writeText("""{"address":"0x42","name":"events","structs":[$struct]}""")
        }
      val config =
        """{"schemaVersion":1,"output":{"directory":"generated","kotlin":{"basePackage":"edge"}},"chains":{"aptos":{"targets":{"test":{"input":{"kind":"moduleAbi","path":${JsonPrimitive(file.absolutePath)}}}}}}} """
      val result =
        CodeGenerator(BackendRegistry().apply { register(AptosBackend) })
          .generate(config, root.toString().toPath())
      assertTrue(result.diagnostics.isNotEmpty())
      assertFalse(root.resolve("generated").toFile().exists())
    }
  }

  @Test
  fun duplicateModulesAndRepeatedCursorsFailWithoutOutput() {
    for ((body, cursor, expected) in
      listOf(
        Triple(
          "[${abi("same", emptyList(), emptyList())},${abi("same", emptyList(), emptyList())}]",
          null,
          "Duplicate Aptos module",
        ),
        Triple("[]", "repeat", "pagination cursor repeated"),
        Triple("{}", null, "must be a JSON array"),
      )) {
      var calls = 0
      val remote =
        object : RemoteJsonClient {
          override fun get(url: String): RemoteJsonResponse {
            calls++
            check(calls <= 3)
            return RemoteJsonResponse(body, cursor)
          }

          override fun post(url: String, body: String): String = error("Unexpected POST")
        }
      val config =
        """{"schemaVersion":1,"output":{"kotlin":{"basePackage":"edge"}},"chains":{"aptos":{"targets":{"test":{"input":{"kind":"accountModules","address":"0x42","network":"testnet"}}}}}}"""
      val result =
        CodeGenerator(BackendRegistry().apply { register(AptosBackend) }, remoteJson = remote)
          .plan(config, ".".toPath())
      assertTrue(result.diagnostics.any { expected in it.message }, result.toString())
    }
  }

  @Test
  fun malformedAndExcessivelyNestedTypesAreRejectedBeforeDependencyReads() {
    for (raw in
      listOf(
        "0x1::../../escape::Thing",
        "0x1::m::S/u64",
        "vector<".repeat(66) + "u8" + ">".repeat(66),
      )) {
      assertFailsWith<IllegalArgumentException> { parseType(raw) }
    }
    assertEquals(xyz.mcxross.codegen.move.MoveType.U64, parseType("u64"))
  }

  private fun abi(module: String, params: List<String>, returns: List<String>): String =
    buildJsonObject {
      put("address", "0x42")
      put("name", module)
      putJsonArray("exposed_functions") {
        add(
          buildJsonObject {
            put("name", "example")
            put("visibility", "public")
            put("is_entry", returns.isEmpty())
            put("is_view", returns.isNotEmpty())
            put("params", JsonArray(params.map(::JsonPrimitive)))
            put("return", JsonArray(returns.map(::JsonPrimitive)))
          }
        )
      }
    }
    .toString()
}
