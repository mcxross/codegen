package xyz.mcxross.codegen.sui

import kotlin.test.*
import okio.FileSystem
import okio.Path.Companion.toPath
import xyz.mcxross.codegen.core.PlanningContext
import xyz.mcxross.codegen.core.RemoteJsonClient
import xyz.mcxross.codegen.core.RemoteJsonResponse

class SuiTypeOriginTest {
  @Test
  fun structsAndEnumsUseTheirOwnDefiningPackage() {
    val resolved =
      resolve(
        """[{"module":"example","struct":"Old","definingId":"0x10"},{"module":"example","struct":"New","definingId":"0x20"}]"""
      )
    val summary = resolved.modules.single().summary
    assertEquals(address("0x10"), summary.structs.getValue("Old").definingAddress)
    assertEquals(address("0x20"), summary.enums.getValue("New").definingAddress)
    assertEquals(address("0x30"), summary.id.address)
  }

  @Test
  fun missingOriginFailsInsteadOfInventingLatestPackageIdentity() {
    val error = assertFailsWith<IllegalStateException> { resolve("[]") }
    assertContains(error.message.orEmpty(), "Missing Sui type origin for example::Old")
  }

  @Test
  fun conflictingOriginFails() {
    val error =
      assertFailsWith<IllegalArgumentException> {
        resolve(
          """[{"module":"example","struct":"Old","definingId":"0x10"},{"module":"example","struct":"Old","definingId":"0x20"}]"""
        )
      }
    assertContains(error.message.orEmpty(), "Conflicting Sui type origins")
  }

  @Test
  fun duplicateNamesAndMissingOrRepeatedCursorsAreRejected() {
    for ((nodes, cursor, expected) in
      listOf(
        Triple("[{\"name\":\"same\"},{\"name\":\"same\"}]", "null", "Duplicate Sui modules"),
        Triple("[]", "null", "Missing Sui pagination cursor"),
        Triple("[]", "\"\"", "Missing Sui pagination cursor"),
        Triple("[]", "\"repeat\"", "pagination cursor repeated"),
      )) {
      var calls = 0
      val remote =
        object : RemoteJsonClient {
          override fun get(url: String): RemoteJsonResponse = error("Unexpected GET")

          override fun post(url: String, body: String): String {
            check(++calls <= 2)
            return """{"data":{"object":{"asMovePackage":{"address":"0x30","typeOrigins":[],"modules":{"nodes":$nodes,"pageInfo":{"hasNextPage":true,"endCursor":$cursor}}}}}}"""
          }
        }
      val error =
        assertFailsWith<IllegalArgumentException> {
          SuiNetworkDiscovery.resolve(
            PlanningContext(FileSystem.SYSTEM, ".".toPath(), "test", remote),
            "0x30",
            "testnet",
            null,
            null,
            null,
          )
        }
      assertContains(error.message.orEmpty(), expected)
    }
  }

  private fun resolve(origins: String): ResolvedPackage {
    val remote =
      object : RemoteJsonClient {
        override fun get(url: String): RemoteJsonResponse = error("Unexpected GET")

        override fun post(url: String, body: String): String {
          val field =
            when {
              "modules(first:" in body -> "modules"
              "functions(first:" in body -> "functions"
              "structs(first:" in body -> "structs"
              "enums(first:" in body -> "enums"
              else -> error("Unexpected query")
            }
          val nodes =
            when (field) {
              "modules" -> """[{"name":"example"}]"""
              "structs" -> """[{"name":"Old","typeParameters":[],"fields":[]}]"""
              "enums" -> """[{"name":"New","typeParameters":[],"variants":[]}]"""
              else -> "[]"
            }
          val page =
            """"$field":{"nodes":$nodes,"pageInfo":{"hasNextPage":false,"endCursor":null}}"""
          val container = if (field == "modules") page else """"module":{$page}"""
          return """{"data":{"object":{"asMovePackage":{"address":"0x30","typeOrigins":$origins,$container}}}}"""
        }
      }
    return SuiNetworkDiscovery.resolve(
      PlanningContext(FileSystem.SYSTEM, ".".toPath(), "test", remote),
      "0x30",
      "testnet",
      null,
      null,
      null,
    )
  }

  private fun address(short: String) = "0x" + short.removePrefix("0x").padStart(64, '0')
}
