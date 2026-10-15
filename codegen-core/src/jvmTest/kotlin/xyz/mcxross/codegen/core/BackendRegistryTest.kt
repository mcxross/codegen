package xyz.mcxross.codegen.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okio.Path.Companion.toPath

@Serializable private data class ThirdConfiguration(val targets: Map<String, String>)

private object ThirdBackend : ChainBackend<ThirdConfiguration> {
  override val id = BackendId("com.example.third")
  override val configurationSerializer = ThirdConfiguration.serializer()
  override val configurationSchema: JsonObject =
    Json.parseToJsonElement("""{"type":"object"}""").jsonObject

  override fun plan(configuration: ThirdConfiguration, context: PlanningContext): PlanningResult =
    PlanningResult(
      configuration.targets.map { (name, value) ->
        TargetPlan(
          id,
          TargetName(name),
          listOf(GeneratedFile("${context.basePackage!!.replace('.', '/')}/Third.kt", value)),
        )
      }
    )
}

class BackendRegistryTest {
  @Test
  fun externalBackendRegistersWithoutCoreChanges() {
    val registry = BackendRegistry().apply { register(ThirdBackend) }
    val configuration =
      """
      {
        "schemaVersion": 1,
        "output": { "kotlin": { "basePackage": "example.generated" } },
        "chains": { "com.example.third": { "targets": { "sample": "content" } } }
      }
      """
        .trimIndent()
    val result = CodeGenerator(registry).plan(configuration, ".".toPath())
    assertTrue(result.diagnostics.isEmpty(), result.diagnostics.toString())
    assertEquals("content", result.targets.single().files.single().content)
    assertTrue(BackendId("com.example.third") in registry.configurationSchemas())
    assertFailsWith<IllegalArgumentException> { registry.register(ThirdBackend) }
  }
}
