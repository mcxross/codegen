package xyz.mcxross.codegen.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okio.Path

@DslMarker public annotation class CodegenDsl

public class CodegenRequest internal constructor(public val document: CodegenDocument) {
  public fun toJson(): String = Json.encodeToString(document)
}

@CodegenDsl
public class CodegenRequestBuilder {
  private var outputDirectory: String = "generated"
  private var basePackage: String? = "generated"
  private var swift: SwiftOutput? = null
  private val chains = linkedMapOf<String, JsonObject>()

  public fun outputDirectory(path: String) {
    outputDirectory = path
  }

  /** Sets the Kotlin base package; `null` generates no Kotlin. */
  public fun basePackage(value: String?) {
    basePackage = value
  }

  public fun swiftOutput(value: SwiftOutput) {
    swift = value
  }

  public fun <C : Any> backend(backend: ChainBackend<C>, configuration: C) {
    require(backend.id.value !in chains) {
      "Backend already configured: ${backend.id}"
    }
    chains[backend.id.value] =
      Json.encodeToJsonElement(backend.configurationSerializer, configuration).jsonObject
  }

  public fun <C : Any> updateBackend(backend: ChainBackend<C>, update: (C?) -> C) {
    val previous =
      chains[backend.id.value]?.let {
        Json.decodeFromJsonElement(backend.configurationSerializer, it)
      }
    chains[backend.id.value] =
      Json.encodeToJsonElement(backend.configurationSerializer, update(previous)).jsonObject
  }

  public fun build(): CodegenRequest =
    CodegenRequest(
      CodegenDocument(
        CodegenSchema.currentVersion,
        OutputConfiguration(outputDirectory, basePackage?.let(::KotlinOutput), swift),
        chains.toMap(),
      )
    )
}

public fun codegenRequest(block: CodegenRequestBuilder.() -> Unit): CodegenRequest =
  CodegenRequestBuilder().apply(block).build()

public fun CodeGenerator.plan(request: CodegenRequest, baseDirectory: Path): PlanningResult =
  plan(request.toJson(), baseDirectory)

public fun CodeGenerator.generate(
  request: CodegenRequest,
  baseDirectory: Path,
  selectedTarget: String? = null,
): PlanningResult = generate(request.toJson(), baseDirectory, selectedTarget)
