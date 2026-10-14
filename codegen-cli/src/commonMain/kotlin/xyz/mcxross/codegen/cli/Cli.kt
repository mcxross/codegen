package xyz.mcxross.codegen.cli

import okio.FileSystem
import okio.Path.Companion.toPath
import xyz.mcxross.codegen.aptos.AptosBackend
import xyz.mcxross.codegen.core.BackendId
import xyz.mcxross.codegen.core.BackendRegistry
import xyz.mcxross.codegen.core.CodeGenerator
import xyz.mcxross.codegen.core.CodegenSchema
import xyz.mcxross.codegen.core.TargetName
import xyz.mcxross.codegen.network.KtorRemoteJsonClient
import xyz.mcxross.codegen.sui.SuiBackend

public class Cli(private val fileSystem: FileSystem = systemFileSystem()) {
  public fun run(arguments: List<String>): Int {
    val command = arguments.firstOrNull() ?: "help"
    if (command in setOf("help", "--help", "-h")) {
      println(help())
      return 0
    }
    if (command !in setOf("validate", "generate", "clean"))
      return usageError("Unknown command: $command")
    var configName: String? = null
    var target: String? = null
    var dryRun = false
    var index = 1
    while (index < arguments.size) {
      when (val flag = arguments[index]) {
        "--config",
        "-c" ->
          configName =
            arguments.getOrNull(++index) ?: return usageError("Missing value after $flag")
        "--target" ->
          target = arguments.getOrNull(++index) ?: return usageError("Missing value after $flag")
        "--dry-run" -> dryRun = true
        "--help",
        "-h" -> {
          println(help())
          return 0
        }
        else -> return usageError("Unknown option: $flag")
      }
      index++
    }
    if (target != null && command == "validate")
      return usageError("--target requires generate or clean")
    if (command == "clean" && target == null)
      return usageError("clean requires --target backend:target")
    if (dryRun && command != "generate") return usageError("--dry-run requires generate")
    if (configName == null) configName = "codegen.json"
    val path = configName.toPath(normalize = true)
    if (!fileSystem.exists(path)) return usageError("Config file not found: $path")
    val content = fileSystem.read(path) { readUtf8() }
    val baseDirectory = path.parent ?: ".".toPath()
    if (!content.contains("\"schemaVersion\""))
      return usageError("Configuration requires schemaVersion ${CodegenSchema.currentVersion}")
    val registry =
      BackendRegistry().apply {
        register(SuiBackend)
        register(AptosBackend)
      }
    if (command == "clean") {
      val parts = target!!.split(':')
      if (parts.size != 2) return usageError("Target must be backend:target")
      val id =
        try {
          BackendId(parts[0])
        } catch (error: IllegalArgumentException) {
          return usageError(error.message ?: "Invalid backend")
        }
      val name =
        try {
          TargetName(parts[1])
        } catch (error: IllegalArgumentException) {
          return usageError(error.message ?: "Invalid target")
        }
      val cleaned = CodeGenerator(registry, fileSystem).clean(content, baseDirectory, id, name)
      if (cleaned.diagnostics.isNotEmpty()) {
        cleaned.diagnostics.forEach { println(it.message) }
        return 1
      }
      println(if (cleaned.removed) "Cleaned $target" else "No owned output for $target")
      return 0
    }
    val client =
      if (
        content.contains("\"onChainPackage\"") ||
          content.contains("\"accountModules\"") ||
          content.contains("\"onChainModule\"")
      )
        KtorRemoteJsonClient()
      else null
    val report =
      try {
        val generator = CodeGenerator(registry, fileSystem, client)
        if (command == "validate" || dryRun) generator.plan(content, baseDirectory)
        else generator.generate(content, baseDirectory, target)
      } finally {
        client?.close()
      }
    if (report.diagnostics.isNotEmpty()) {
      report.diagnostics.forEach { diagnostic ->
        println(
          "${diagnostic.target?.let { "$it: " } ?: ""}${diagnostic.message}${diagnostic.location?.let { " ($it)" } ?: ""}"
        )
      }
      return 1
    }
    if (target != null && report.targets.none { "${it.backendId}:${it.targetName}" == target })
      return usageError("Unknown target: $target")
    val displayedTargets =
      report.targets.filter { target == null || "${it.backendId}:${it.targetName}" == target }
    val action = if (command == "validate") "Validated" else if (dryRun) "Planned" else "Generated"
    println("$action ${displayedTargets.size} target(s)")
    displayedTargets
      .flatMap { it.runtimes }
      .distinct()
      .forEach { println("Requires ${it.coordinate}:${it.version}") }
    return 0
  }

  private fun usageError(message: String): Int {
    println(message)
    return 1
  }

  private fun help(): String =
    """
    codegen validate [--config path]
    codegen generate [--config path] [--target backend:target] [--dry-run]
    codegen clean [--config path] --target backend:target
    """
      .trimIndent()
}
