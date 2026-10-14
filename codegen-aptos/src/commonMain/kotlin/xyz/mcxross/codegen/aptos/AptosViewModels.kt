package xyz.mcxross.codegen.aptos

import xyz.mcxross.codegen.core.*
import xyz.mcxross.codegen.move.*

/**
 * Generates only models reachable from selected view returns, with concrete generic substitution.
 */
internal class AptosViewModels(private val module: (ModuleId) -> ModuleAbi) {
  private data class Model(val name: String, val type: MoveType.Datatype, val abi: StructAbi)

  private val models = linkedMapOf<MoveType.Datatype, Model>()
  private val names = mutableMapOf<String, MoveType.Datatype>()
  private val visiting = mutableSetOf<MoveType.Datatype>()

  fun type(value: MoveType): String =
    when {
      value is MoveType.Vector -> "List<${type(value.elementType)}>"
      value is MoveType.Datatype && isOption(value) ->
        "MoveOption<${type(value.typeArguments.single().argument)}>"
      value is MoveType.Datatype && !isBuiltin(value) -> model(value).name
      else -> kotlinType(value)
    }

  fun decode(value: MoveType, input: String): String =
    when {
      value is MoveType.Vector ->
        "$input.jsonArray.map { element -> ${decode(value.elementType, "element")} }"
      value is MoveType.Datatype && isOption(value) ->
        "decodeMoveOption($input) { element -> ${decode(value.typeArguments.single().argument, "element")} }"
      value is MoveType.Datatype && !isBuiltin(value) -> "${model(value).name}.decode($input)"
      else -> xyz.mcxross.codegen.aptos.decode(value, input)
    }

  fun argumentType(value: MoveType): String {
    validateArgument(value)
    return type(value)
  }

  private fun validateArgument(value: MoveType) {
    when {
      value is MoveType.Vector -> validateArgument(value.elementType)
      value is MoveType.Datatype && isOption(value) ->
        validateArgument(value.typeArguments.single().argument)
      value is MoveType.Datatype && !isBuiltin(value) -> {
        val model = model(value)
        require("copy" in model.abi.abilities && "key" !in model.abi.abilities) {
          "Aptos argument struct must have copy and no key: $value"
        }
        (model.abi.fields + model.abi.variants.flatMap { it.fields }).forEach {
          validateArgument(substitute(parseType(it.type), value))
        }
      }
      else -> kotlinType(value)
    }
  }

  fun encodeArgument(value: MoveType, input: String): String =
    when {
      value is MoveType.Vector ->
        "MoveArgument.Vector($input.map { element -> ${encodeArgument(value.elementType, "element")} })"
      value is MoveType.Datatype && isOption(value) ->
        "$input.argument { element -> ${encodeArgument(value.typeArguments.single().argument, "element")} }"
      value is MoveType.Datatype && !isBuiltin(value) -> "$input.toMoveArgument()"
      else -> encode(value, input)
    }

  private fun isBuiltin(value: MoveType.Datatype): Boolean =
    isObject(value) ||
      isOption(value) ||
      (value.module.address == "0x1" && value.module.name == "string" && value.name == "String")

  private fun model(value: MoveType.Datatype): Model {
    require(value !in visiting) { "Recursive Aptos value layout: $value" }
    models[value]?.let {
      return it
    }
    require(models.size < 512 && visiting.size < 64) {
      "Aptos value model expansion limit exceeded"
    }
    val abi =
      module(value.module).structs.singleOrNull { it.name == value.name }
        ?: throw IllegalArgumentException("Missing Aptos struct ABI: $value")
    require(value.typeArguments.size == abi.genericTypeParams.size) {
      "Aptos struct type-argument arity mismatch: $value"
    }
    // Stable identity suffix avoids collisions across addresses and concrete instantiations.
    val hash =
      value
        .toString()
        .encodeToByteArray()
        .fold(14695981039346656037uL) { h, b ->
          (h xor b.toUByte().toULong()) * 1099511628211uL
        }
        .toString(16)
    val name = safeIdentifier("Value_${value.module.name}_${value.name}_$hash")
    require(names.put(name, value).let { it == null || it == value }) {
      "Aptos value model name collision: $name"
    }
    visiting += value
    val model = Model(name, value, abi)
    (abi.fields + abi.variants.flatMap { it.fields }).forEach {
      type(substitute(parseType(it.type), value))
    }
    visiting -= value
    models[value] = model
    return model
  }

  private fun substitute(type: MoveType, owner: MoveType.Datatype): MoveType =
    when (type) {
      is MoveType.IndexedTypeParameter ->
        owner.typeArguments.getOrNull(type.index)?.argument
          ?: throw IllegalArgumentException("Unbound struct type parameter T${type.index}")
      is MoveType.Vector -> MoveType.Vector(substitute(type.elementType, owner))
      is MoveType.Datatype ->
        type.copy(
          typeArguments =
            type.typeArguments.map { it.copy(argument = substitute(it.argument, owner)) }
        )
      else -> type
    }

  fun render(writer: KotlinWriter) {
    for (model in models.values.sortedBy { it.name }) {
      val (name, owner, abi) = model
      val encodable = runCatching { validateArgument(owner) }.isSuccess
      fun arguments(fields: List<FieldAbi>): String =
        fields.joinToString(", ") {
          encodeArgument(substitute(parseType(it.type), owner), safeIdentifier(it.name))
        }
      fun parameters(fields: List<FieldAbi>): String {
        require(fields.map { safeIdentifier(it.name) }.distinct().size == fields.size) {
          "Duplicate fields in $owner"
        }
        return fields.joinToString(", ") {
          "public val ${safeIdentifier(it.name)}: ${type(substitute(parseType(it.type), owner))}"
        }
      }
      fun values(fields: List<FieldAbi>): String =
        fields.joinToString(", ") {
          decode(substitute(parseType(it.type), owner), "obj.getValue(${quote(it.name)})")
        }
      if (abi.isEnum) {
        require(abi.fields.isEmpty() && abi.variants.isNotEmpty()) { "Invalid enum ABI: $owner" }
        require(abi.variants.map { it.name }.distinct().size == abi.variants.size) {
          "Duplicate enum variants: $owner"
        }
        writer.line("public sealed interface $name {")
        writer.indented {
          for (variant in abi.variants) {
            val variantName = safeIdentifier(variant.name)
            require(variantName != "Companion") { "Reserved enum variant name: $variantName" }
            if (variant.fields.isEmpty()) line("public data object $variantName : $name")
            else line("public data class $variantName(${parameters(variant.fields)}) : $name")
          }
          if (encodable) {
            line("public fun toMoveArgument(): MoveArgument = when (this) {")
            indented {
              abi.variants.forEachIndexed { index, variant ->
                line(
                  "${if (variant.fields.isEmpty()) "" else "is "}${safeIdentifier(variant.name)} -> enumArgument($index, listOf(${arguments(variant.fields)}))"
                )
              }
            }
            line("}")
          }
          line("public companion object {")
          indented {
            line("public fun decode(value: JsonElement): $name {")
            indented {
              line("val obj = value.jsonObject")
              line("val variant = obj.getValue(\"__variant__\").jsonPrimitive")
              line("require(variant.isString) { \"Expected enum variant string\" }")
              line("return when (variant.content) {")
              indented {
                abi.variants.forEach { variant ->
                  line(
                    "${quote(variant.name)} -> ${safeIdentifier(variant.name)}${if (variant.fields.isEmpty()) "" else "(${values(variant.fields)})"}"
                  )
                }
                line("else -> throw IllegalArgumentException(\"Unknown $name variant\")")
              }
              line("}")
            }
            line("}")
          }
          line("}")
        }
        writer.line("}")
      } else {
        require(abi.variants.isEmpty()) { "Unexpected variants on struct $owner" }
        writer.line(
          "public ${if (abi.fields.isEmpty()) "class" else "data class"} $name(${parameters(abi.fields)}) {"
        )
        writer.indented {
          if (encodable)
            line(
              "public fun toMoveArgument(): MoveArgument = structArgument(listOf(${arguments(abi.fields)}))"
            )
          line("public companion object {")
          indented {
            line("public fun decode(value: JsonElement): $name {")
            indented {
              line("val obj = value.jsonObject")
              line("return $name(${values(abi.fields)})")
            }
            line("}")
          }
          line("}")
        }
        writer.line("}")
      }
    }
  }
}
