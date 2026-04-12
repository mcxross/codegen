package xyz.mcxross.codegen

import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM

class Cli(private val fileSystem: FileSystem) {
  fun run(arguments: List<String>): Int {
    if (arguments.isEmpty() || arguments.first() in setOf("help", "--help", "-h")) {
      print(help())
      return 0
    }

    return when (arguments.first()) {
      "generate" -> runGenerate(arguments.drop(1))
      else -> {
        println("Unknown command: ${arguments.first()}\n")
        print(help())
        1
      }
    }
  }

  private fun runGenerate(arguments: List<String>): Int {
    var configPath = "sui-codegen.json"
    var index = 0
    while (index < arguments.size) {
      when (val token = arguments[index]) {
        "--config", "-c" -> {
          index += 1
          configPath = arguments.getOrNull(index) ?: return usageError("Missing value after $token")
        }

        "--help", "-h" -> {
          print(generateHelp())
          return 0
        }

        else -> return usageError("Unknown flag for generate: $token")
      }
      index += 1
    }

    val path = configPath.toPath(normalize = true)
    if (!fileSystem.exists(path)) {
      return usageError("Config file not found: $configPath")
    }

    val config = json.decodeFromString<CodegenConfig>(fileSystem.read(path) { readUtf8() })
    Generator(fileSystem).generate(config)
    println("Generated Kotlin clients into ${config.outputDir}")
    return 0
  }

  private fun usageError(message: String): Int {
    println(message)
    return 1
  }

  private fun help(): String =
    """
    sui-kotlin-codegen

    Commands:
      generate    Generate Kotlin Move clients from Sui package summaries

    Run `generate --help` for command-specific usage.
    """.trimIndent() + "\n"

  private fun generateHelp(): String =
    """
    Usage:
      sui-kotlin-codegen generate [--config path]

    Flags:
      -c, --config    Path to a JSON config file. Defaults to ./sui-codegen.json
    """.trimIndent() + "\n"
}
