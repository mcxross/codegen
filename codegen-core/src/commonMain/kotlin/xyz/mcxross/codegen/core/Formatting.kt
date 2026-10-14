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
