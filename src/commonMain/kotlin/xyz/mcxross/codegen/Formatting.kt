package xyz.mcxross.codegen

fun quote(value: String): String =
  buildString(value.length + 2) {
    append('"')
    value.forEach { ch ->
      when (ch) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> append(ch)
        }
     }
    append('"')
    }

fun kdoc(text: String?, indent: String = ""): String {
  if (text.isNullOrBlank()) return ""
  val lines = text.trim().lines()
  return buildString {
    append(indent).appendLine("/**")
    lines.forEach { line -> append(indent).append(" * ").appendLine(line.trimEnd()) }
    append(indent).appendLine(" */")
    }
}

class KotlinWriter(initialCapacity: Int = 4096) {
  private val builder = StringBuilder(initialCapacity)
  private var indentLevel = 0

  fun line(value: String = "") {
    repeat(indentLevel) { builder.append("   ") }
    builder.appendLine(value)
    }

  fun raw(value: String) {
    builder.append(value)
    }

  fun indented(block: KotlinWriter.() -> Unit) {
    indentLevel += 1
    block()
    indentLevel -= 1
    }

  override fun toString(): String = builder.toString()
}
