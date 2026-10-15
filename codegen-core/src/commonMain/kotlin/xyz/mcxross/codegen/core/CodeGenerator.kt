package xyz.mcxross.codegen.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

public data class BackendId(public val value: String) {
  init {
    require(
      value == "sui" ||
        value == "aptos" ||
        Regex("[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*)+").matches(value)
    ) {
      "Backend ID must be a built-in ID or an owner-qualified lowercase name: $value"
    }
  }

  public override fun toString(): String = value
}

public data class TargetName(public val value: String) {
  init {
    require(
      Regex("[a-z][a-z0-9_]*").matches(value) &&
        value !in setOf("runtime", "support", "deps") &&
        safeIdentifier(value) == value
    ) {
      "Target name must be a lowercase Kotlin-safe identifier: $value"
    }
  }

  public override fun toString(): String = value
}

@Serializable public data class KotlinOutput(public val basePackage: String)

@Serializable
public data class OutputConfiguration(
  public val directory: String = "./generated",
  public val kotlin: KotlinOutput? = null,
  public val swift: SwiftOutput? = null,
)

public object CodegenSchema {
  public const val currentVersion: Int = 1
}

@Serializable
public data class CodegenDocument(
  public val schemaVersion: Int,
  public val output: OutputConfiguration,
  public val chains: Map<String, JsonObject>,
)

public data class Diagnostic(
  public val message: String,
  public val target: String? = null,
  public val location: String? = null,
)

public enum class OutputRoot(public val directory: String) {
  KOTLIN("kotlin"),
  SWIFT("swift"),
}

public data class GeneratedFile(
  public val relativePath: String,
  public val content: String,
  public val root: OutputRoot = OutputRoot.KOTLIN,
) {
  public val ownedPath: String
    get() = "${root.directory}/$relativePath"
}

public data class RuntimeRequirement(public val coordinate: String, public val version: String)

public data class TargetPlan(
  public val backendId: BackendId,
  public val targetName: TargetName,
  public val files: List<GeneratedFile>,
  public val runtimes: List<RuntimeRequirement> = emptyList(),
)

public data class PlanningResult(
  public val targets: List<TargetPlan> = emptyList(),
  public val diagnostics: List<Diagnostic> = emptyList(),
)

public data class CleanResult(
  public val removed: Boolean,
  public val diagnostics: List<Diagnostic> = emptyList(),
)

public class PlanningContext(
  public val fileSystem: FileSystem,
  public val baseDirectory: Path,
  /** Null when `output.kotlin` is not configured, so backends generate no Kotlin. */
  public val basePackage: String?,
  public val remoteJson: RemoteJsonClient? = null,
  public val swift: SwiftPlanning? = null,
) {
  public fun resolve(path: String): Path {
    val value = path.toPath(normalize = true)
    return if (value.isAbsolute) value else baseDirectory / value
  }
}

/** Transport supplied by a frontend for chain-specific on-chain inputs. */
public interface RemoteJsonClient {
  public fun get(url: String): RemoteJsonResponse

  public fun post(url: String, body: String): String
}

public data class RemoteJsonResponse(public val body: String, public val nextCursor: String? = null)

public interface ChainBackend<C : Any> {
  public val id: BackendId
  public val configurationSerializer: KSerializer<C>
  /** A JSON Schema fragment for this backend's configuration, when available. */
  public val configurationSchema: JsonObject?
    get() = null

  public fun plan(configuration: C, context: PlanningContext): PlanningResult
}

private class RegisteredBackend<C : Any>(private val backend: ChainBackend<C>) {
  val schema: JsonObject?
    get() = backend.configurationSchema

  fun plan(value: JsonObject, context: PlanningContext, json: Json): PlanningResult =
    backend.plan(json.decodeFromJsonElement(backend.configurationSerializer, value), context)
}

public class BackendRegistry {
  private val backends = linkedMapOf<BackendId, RegisteredBackend<*>>()

  public fun <C : Any> register(backend: ChainBackend<C>) {
    require(backend.id !in backends) {
      "Duplicate backend ID: ${backend.id}"
    }
    backends[backend.id] = RegisteredBackend(backend)
  }

  public fun configurationSchemas(): Map<BackendId, JsonObject> =
    backends.mapNotNull { (id, backend) -> backend.schema?.let { id to it } }.toMap()

  internal fun plan(
    id: BackendId,
    value: JsonObject,
    context: PlanningContext,
    json: Json,
  ): PlanningResult {
    val backend =
      backends[id]
        ?: return PlanningResult(diagnostics = listOf(Diagnostic("Unknown backend: $id")))
    return backend.plan(value, context, json)
  }
}

public class CodeGenerator(
  private val registry: BackendRegistry,
  private val fileSystem: FileSystem = systemFileSystem(),
  private val remoteJson: RemoteJsonClient? = null,
) {
  private val json = Json { ignoreUnknownKeys = false }

  public fun plan(configuration: String, baseDirectory: Path): PlanningResult {
    val document =
      try {
        rejectDuplicateKeys(configuration)
        json.decodeFromString<CodegenDocument>(configuration)
      } catch (error: IllegalArgumentException) {
        return PlanningResult(
          diagnostics = listOf(Diagnostic(error.message ?: "Invalid configuration"))
        )
      }
    if (document.schemaVersion != CodegenSchema.currentVersion) {
      return PlanningResult(
        diagnostics = listOf(Diagnostic("Unsupported schemaVersion: ${document.schemaVersion}"))
      )
    }
    if (document.chains.isEmpty()) {
      return PlanningResult(
        diagnostics = listOf(Diagnostic("Configure at least one chain and target"))
      )
    }
    if (document.output.kotlin == null && document.output.swift == null) {
      return PlanningResult(
        diagnostics = listOf(Diagnostic("Configure output.kotlin, output.swift, or both"))
      )
    }
    val basePackage = document.output.kotlin?.basePackage
    if (basePackage != null && !isPackageName(basePackage)) {
      return PlanningResult(
        diagnostics = listOf(Diagnostic("Invalid Kotlin basePackage: $basePackage"))
      )
    }
    val swift =
      document.output.swift?.let { output ->
        val resolver = PlanningContext(fileSystem, baseDirectory, basePackage)
        try {
          SwiftPlanning.resolve(
            output,
            resolver.resolve(document.output.directory),
            fileSystem,
            resolver::resolve,
          )
        } catch (error: IllegalArgumentException) {
          return PlanningResult(
            diagnostics =
              listOf(Diagnostic(error.message ?: "Invalid Swift output", location = "output.swift"))
          )
        }
      }
    val context = PlanningContext(fileSystem, baseDirectory, basePackage, remoteJson, swift)
    val plans = mutableListOf<TargetPlan>()
    val diagnostics = mutableListOf<Diagnostic>()
    for ((rawId, value) in document.chains.toList().sortedBy { it.first }) {
      val id =
        try {
          BackendId(rawId)
        } catch (error: IllegalArgumentException) {
          diagnostics += Diagnostic(error.message ?: "Invalid backend ID")
          continue
        }
      try {
        val result = registry.plan(id, value, context, json)
        plans += result.targets
        diagnostics += result.diagnostics
      } catch (error: kotlinx.serialization.SerializationException) {
        diagnostics +=
          Diagnostic(error.message ?: "Invalid backend configuration", location = "chains.$rawId")
      } catch (error: IllegalArgumentException) {
        diagnostics +=
          Diagnostic(error.message ?: "Invalid backend configuration", location = "chains.$rawId")
      }
    }
    val identities = mutableSetOf<Pair<BackendId, TargetName>>()
    for (plan in plans) {
      if (!identities.add(plan.backendId to plan.targetName)) {
        diagnostics += Diagnostic("Duplicate target: ${plan.backendId}:${plan.targetName}")
      }
      val paths = mutableSetOf<String>()
      for (file in plan.files) {
        if (!isSafeRelativePath(file.relativePath))
          diagnostics +=
            Diagnostic(
              "Unsafe generated path: ${file.relativePath}",
              "${plan.backendId}:${plan.targetName}",
            )
        if (!paths.add(file.ownedPath.lowercase()))
          diagnostics +=
            Diagnostic(
              "Generated filename collision: ${file.ownedPath}",
              "${plan.backendId}:${plan.targetName}",
            )
      }
    }
    if (plans.isEmpty() && diagnostics.isEmpty())
      diagnostics += Diagnostic("Configure at least one target")
    if (diagnostics.isEmpty()) {
      try {
        OwnedOutputWriter(fileSystem)
          .validateRoots(context.resolve(document.output.directory), plans)
      } catch (error: IllegalArgumentException) {
        diagnostics += Diagnostic(error.message ?: "Invalid output allocation")
      }
    }
    return PlanningResult(if (diagnostics.isEmpty()) plans else emptyList(), diagnostics)
  }

  public fun generate(
    configuration: String,
    baseDirectory: Path,
    selectedTarget: String? = null,
  ): PlanningResult {
    val result = plan(configuration, baseDirectory)
    if (result.diagnostics.isNotEmpty()) return result
    val document = json.decodeFromString<CodegenDocument>(configuration)
    val outputRoot =
      PlanningContext(fileSystem, baseDirectory, document.output.kotlin?.basePackage)
        .resolve(document.output.directory)
    val selected =
      result.targets.filter {
        selectedTarget == null || "${it.backendId}:${it.targetName}" == selectedTarget
      }
    if (selectedTarget != null && selected.isEmpty())
      return PlanningResult(diagnostics = listOf(Diagnostic("Unknown target: $selectedTarget")))
    return try {
      OwnedOutputWriter(fileSystem).write(outputRoot, selected)
      PlanningResult(selected)
    } catch (error: IllegalArgumentException) {
      PlanningResult(diagnostics = listOf(Diagnostic(error.message ?: "Invalid output ownership")))
    } catch (error: okio.IOException) {
      PlanningResult(
        diagnostics = listOf(Diagnostic(error.message ?: "Cannot write generated output"))
      )
    }
  }

  /** Cleans an owned target even after it has been removed from `chains`. */
  public fun clean(
    configuration: String,
    baseDirectory: Path,
    backendId: BackendId,
    targetName: TargetName,
  ): CleanResult {
    val document =
      try {
        rejectDuplicateKeys(configuration)
        json.decodeFromString<CodegenDocument>(configuration)
      } catch (error: IllegalArgumentException) {
        return CleanResult(false, listOf(Diagnostic(error.message ?: "Invalid configuration")))
      }
    if (document.schemaVersion != CodegenSchema.currentVersion)
      return CleanResult(
        false,
        listOf(Diagnostic("Unsupported schemaVersion: ${document.schemaVersion}")),
      )
    val outputRoot =
      PlanningContext(fileSystem, baseDirectory, document.output.kotlin?.basePackage)
        .resolve(document.output.directory)
    return try {
      CleanResult(OwnedOutputWriter(fileSystem).clean(outputRoot, backendId, targetName))
    } catch (error: IllegalArgumentException) {
      CleanResult(false, listOf(Diagnostic(error.message ?: "Invalid output ownership")))
    } catch (error: okio.IOException) {
      CleanResult(false, listOf(Diagnostic(error.message ?: "Cannot clean generated output")))
    }
  }
}

private fun isPackageName(value: String): Boolean =
  value.isNotBlank() &&
    value.split('.').all {
      Regex("[A-Za-z_][A-Za-z0-9_]*").matches(it) && safeIdentifier(it) == it
    }

internal fun isSafeRelativePath(value: String): Boolean =
  value.isNotBlank() &&
    !value.startsWith('/') &&
    value.split('/').all {
      it.isNotBlank() && it != "." && it != ".." && '\\' !in it && ':' !in it
    }

internal fun backendSegment(id: BackendId): String = id.value.replace('.', '_')

private fun rejectDuplicateKeys(source: String) {
  // A small lexical pass is needed because JsonObject has already discarded repeated keys.
  var index = 0
  val keys = mutableListOf<MutableSet<String>?>()
  fun string(): String {
    val start = index++
    while (index < source.length) {
      when (source[index++]) {
        '\\' -> index++
        '"' -> return Json.decodeFromString<String>(source.substring(start, index))
      }
    }
    error("Unterminated JSON string")
  }
  while (index < source.length) {
    when (source[index]) {
      '{' -> {
        keys += mutableSetOf<String>()
        index++
      }
      '[' -> {
        keys += null
        index++
      }
      '}',
      ']' -> {
        if (keys.isNotEmpty()) keys.removeAt(keys.lastIndex)
        index++
      }
      '"' -> {
        val value = string()
        while (index < source.length && source[index].isWhitespace()) index++
        if (source.getOrNull(index) == ':' && keys.lastOrNull() != null) {
          require(keys.last()!!.add(value)) { "Duplicate JSON key: $value" }
        }
      }
      else -> index++
    }
  }
}
