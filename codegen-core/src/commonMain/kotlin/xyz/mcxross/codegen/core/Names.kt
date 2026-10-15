package xyz.mcxross.codegen.core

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
    "typeof",
    "val",
    "var",
    "when",
    "while",
    "actual",
    "abstract",
    "annotation",
    "companion",
    "const",
    "crossinline",
    "data",
    "enum",
    "expect",
    "external",
    "final",
    "infix",
    "inline",
    "inner",
    "internal",
    "lateinit",
    "noinline",
    "open",
    "operator",
    "out",
    "override",
    "private",
    "protected",
    "public",
    "reified",
    "sealed",
    "suspend",
    "tailrec",
    "value",
    "vararg",
    "by",
    "catch",
    "constructor",
    "delegate",
    "dynamic",
    "field",
    "file",
    "finally",
    "get",
    "import",
    "init",
    "param",
    "property",
    "receiver",
    "set",
    "setparam",
    "where",
  )

private val swiftKeywords =
  setOf(
    "associatedtype",
    "borrowing",
    "class",
    "consuming",
    "deinit",
    "enum",
    "extension",
    "fileprivate",
    "func",
    "import",
    "init",
    "inout",
    "internal",
    "let",
    "nonisolated",
    "open",
    "operator",
    "private",
    "precedencegroup",
    "protocol",
    "public",
    "rethrows",
    "static",
    "struct",
    "subscript",
    "typealias",
    "var",
    "break",
    "case",
    "catch",
    "continue",
    "default",
    "defer",
    "do",
    "else",
    "fallthrough",
    "for",
    "guard",
    "if",
    "in",
    "repeat",
    "return",
    "switch",
    "throw",
    "where",
    "while",
    "Any",
    "as",
    "await",
    "false",
    "is",
    "nil",
    "self",
    "Self",
    "super",
    "throws",
    "true",
    "try",
    "Type",
    "Protocol",
  )

public fun safeSwiftIdentifier(value: String): String {
  val cleaned = value.replace(Regex("[^A-Za-z0-9_]"), "_").trim('_').ifBlank { "generated" }
  val prefixed = if (cleaned.first().isDigit()) "_$cleaned" else cleaned
  return if (prefixed in swiftKeywords) "`$prefixed`" else prefixed
}

public fun validateExplicitSwiftSymbol(value: String): String {
  require(Regex("[A-Za-z_][A-Za-z0-9_]*").matches(value) && safeSwiftIdentifier(value) == value) {
    "Invalid Swift symbol override: $value"
  }
  return value
}

public fun sanitizePackageSegment(value: String): String {
  val cleaned =
    value.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_').ifBlank { "generated" }

  val prefixed = if (cleaned.first().isDigit()) "pkg_$cleaned" else cleaned
  return if (prefixed in kotlinKeywords) "${prefixed}_pkg" else prefixed
}

public fun safeIdentifier(value: String): String {
  val cleaned = value.replace(Regex("[^A-Za-z0-9_]"), "_").trim('_').ifBlank { "generated" }

  val prefixed = if (cleaned.first().isDigit()) "_$cleaned" else cleaned
  return if (prefixed in kotlinKeywords) "_$prefixed" else prefixed
}

/** Explicit overrides must already be valid; silently rewriting one can create a collision. */
public fun validateExplicitSymbol(value: String): String {
  require(Regex("[A-Za-z_][A-Za-z0-9_]*").matches(value) && safeIdentifier(value) == value) {
    "Invalid Kotlin symbol override: $value"
  }
  return value
}

public fun snakeToCamel(value: String): String {
  val chunks = value.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }
  if (chunks.isEmpty()) return "generated"
  return buildString {
    append(chunks.first().lowercase())
    chunks.drop(1).forEach { chunk ->
      append(chunk.replaceFirstChar { it.uppercase() })
    }
  }
}

public fun snakeToPascal(value: String): String =
  value
    .split(Regex("[^A-Za-z0-9]+"))
    .filter { it.isNotBlank() }
    .joinToString(separator = "") { chunk ->
      chunk.lowercase().replaceFirstChar { it.uppercase() }
    }
    .ifBlank { "Generated" }

public fun moduleObjectName(moduleName: String): String = "${snakeToPascal(moduleName)}Module"
