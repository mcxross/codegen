package xyz.mcxross.codegen

private val kotlinKeywords =
  setOf(
    "as",
    "break",
    "class",
    "continue",
    "do",
    "else",
    "false",
    "for",
    "fun",
    "if",
    "in",
    "interface",
    "is",
    "null",
    "object",
    "package",
    "return",
    "super",
    "this",
    "throw",
    "true",
    "try",
    "typealias",
    "val",
    "var",
    "when",
    "while",
  )

fun sanitizePackageSegment(value: String): String {
  val cleaned =
    value
      .lowercase()
      .replace(Regex("[^a-z0-9_]"), "_")
      .trim('_')
      .ifBlank { "generated" }

  val prefixed = if (cleaned.first().isDigit()) "pkg_$cleaned" else cleaned
  return if (prefixed in kotlinKeywords) "${prefixed}_pkg" else prefixed
}

fun safeIdentifier(value: String): String {
  val cleaned =
    value
      .replace(Regex("[^A-Za-z0-9_]"), "_")
      .trim('_')
      .ifBlank { "generated" }

  val prefixed = if (cleaned.first().isDigit()) "_$cleaned" else cleaned
  return if (prefixed in kotlinKeywords) "_$prefixed" else prefixed
}

fun snakeToCamel(value: String): String {
  val chunks = value.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }
  if (chunks.isEmpty()) return "generated"
  return buildString {
    append(chunks.first().lowercase())
    chunks.drop(1).forEach { chunk ->
      append(chunk.replaceFirstChar { it.uppercase() })
    }
  }
}

fun snakeToPascal(value: String): String =
  value
    .split(Regex("[^A-Za-z0-9]+"))
    .filter { it.isNotBlank() }
    .joinToString(separator = "") { chunk -> chunk.lowercase().replaceFirstChar { it.uppercase() } }
    .ifBlank { "Generated" }

fun moduleObjectName(moduleName: String): String = "${snakeToPascal(moduleName)}Module"
