package xyz.mcxross.codegen.core

public fun quote(value: String): String =
  buildString(value.length + 2) {
    append('"')
    value.forEach { ch ->
      when (ch) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '$' -> append("\\$")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else ->
          if (ch.code < 0x20) append("\\u" + ch.code.toString(16).padStart(4, '0')) else append(ch)
      }
    }
    append('"')
  }

public fun kdoc(text: String?, indent: String = ""): String {
  if (text.isNullOrBlank()) return ""
  val lines = text.trim().lines()
  return buildString {
    append(indent).appendLine("/**")
    lines.forEach { line ->
      append(indent).append(" * ").appendLine(line.trimEnd().replace("*/", "* /"))
    }
    append(indent).appendLine(" */")
  }
}

public fun swiftQuote(value: String): String =
  buildString(value.length + 2) {
    append('"')
    value.forEach { ch ->
      when (ch) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        '\u0000' -> append("\\0")
        else ->
          if (ch.code < 0x20 || ch.code == 0x7f) append("\\u{" + ch.code.toString(16) + "}")
          else append(ch)
      }
    }
    append('"')
  }

public fun swiftDoc(text: String?, indent: String = ""): String {
  if (text.isNullOrBlank()) return ""
  val lines = text.lines().dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
  // Move doc comments keep the space after `///`; drop the indentation all lines share.
  val margin = lines.filter { it.isNotBlank() }.minOf { line -> line.takeWhile { it == ' ' }.length }
  return buildString {
    lines.forEach { line ->
      val content = line.drop(margin).trimEnd()
      append(indent).append("///").appendLine(if (content.isEmpty()) "" else " $content")
    }
  }
}

public class SwiftWriter(initialCapacity: Int = 4096) {
  private val builder = StringBuilder(initialCapacity)
  private var indentLevel = 0

  public fun line(value: String = "") {
    if (value.isNotEmpty()) repeat(indentLevel) { builder.append("  ") }
    builder.appendLine(value)
  }

  public fun raw(value: String) {
    builder.append(value)
  }

  public fun indented(block: SwiftWriter.() -> Unit) {
    indentLevel += 1
    block()
    indentLevel -= 1
  }

  public val indent: String
    get() = "  ".repeat(indentLevel)

  override fun toString(): String = builder.toString()
}

public class KotlinWriter(initialCapacity: Int = 4096) {
  private val builder = StringBuilder(initialCapacity)
  private var indentLevel = 0

  public fun line(value: String = "") {
    repeat(indentLevel) { builder.append("   ") }
    builder.appendLine(value)
  }

  public fun raw(value: String) {
    builder.append(value)
  }

  public fun indented(block: KotlinWriter.() -> Unit) {
    indentLevel += 1
    block()
    indentLevel -= 1
  }

  override fun toString(): String = builder.toString()
}
