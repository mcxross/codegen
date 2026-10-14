package xyz.mcxross.codegen.sui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import xyz.mcxross.codegen.move.*

internal object SummaryParser {
  fun parseModuleSummary(content: String): ModuleSummary {
    val root = json.parseToJsonElement(content).jsonObject
    return ModuleSummary(
      id = parseModuleId(root.requireObject("id")),
      doc = root.optionalString("doc"),
      functions =
        root.requireObject("functions").mapValues { (_, value) ->
          parseFunctionSummary(value.jsonObject)
        },
      structs =
        root.requireObject("structs").mapValues { (_, value) ->
          parseStructSummary(value.jsonObject)
        },
      enums =
        root.requireObject("enums").mapValues { (_, value) ->
          parseEnumSummary(value.jsonObject)
        },
    )
  }

  private fun parseFunctionSummary(value: JsonObject): FunctionSummary =
    FunctionSummary(
      index = value.requireULong("index"),
      doc = value.optionalString("doc"),
      visibility = MoveVisibility.fromRaw(value.requireString("visibility")),
      entry = value.requireBoolean("entry"),
      macro = value.optionalBoolean("macro_") ?: false,
      typeParameters =
        value.requireArray("type_parameters").map { parseDatatypeParameter(it.jsonObject) },
      parameters = value.requireArray("parameters").map { parseParameterSummary(it.jsonObject) },
      returns = value.requireArray("return_").map(::parseMoveType),
    )

  private fun parseStructSummary(value: JsonObject): StructSummary =
    StructSummary(
      index = value.requireULong("index"),
      doc = value.optionalString("doc"),
      typeParameters =
        value.requireArray("type_parameters").map { parseDatatypeParameter(it.jsonObject) },
      fields = parseFieldsSummary(value.requireObject("fields")),
    )

  private fun parseEnumSummary(value: JsonObject): EnumSummary =
    EnumSummary(
      index = value.requireULong("index"),
      doc = value.optionalString("doc"),
      typeParameters =
        value.requireArray("type_parameters").map { parseDatatypeParameter(it.jsonObject) },
      variants =
        value.requireObject("variants").mapValues { (_, entry) ->
          parseVariantSummary(entry.jsonObject)
        },
    )

  private fun parseVariantSummary(value: JsonObject): VariantSummary =
    VariantSummary(
      index = value.requireULong("index"),
      doc = value.optionalString("doc"),
      fields = parseFieldsSummary(value.requireObject("fields")),
    )

  private fun parseFieldsSummary(value: JsonObject): FieldsSummary =
    FieldsSummary(
      positionalFields = value.requireBoolean("positional_fields"),
      fields =
        value.requireObject("fields").mapValues { (_, entry) ->
          parseFieldSummary(entry.jsonObject)
        },
    )

  private fun parseFieldSummary(value: JsonObject): FieldSummary =
    FieldSummary(
      index = value.requireULong("index"),
      doc = value.optionalString("doc"),
      type = parseMoveType(value.require("type_")),
    )

  private fun parseParameterSummary(value: JsonObject): ParameterSummary =
    ParameterSummary(
      name = value.optionalString("name"),
      type = parseMoveType(value.require("type_")),
    )

  private fun parseDatatypeParameter(value: JsonObject): DatatypeParameter =
    DatatypeParameter(
      phantom = value["phantom"]?.jsonPrimitive?.booleanOrNull == true,
      name = value.optionalString("name"),
    )

  private fun parseModuleId(value: JsonObject): ModuleId =
    ModuleId(address = value.requireString("address"), name = value.requireString("name"))

  fun parseMoveType(value: JsonElement): MoveType {
    if (value is JsonPrimitive && value.isString) {
      return when (val raw = value.content) {
        "bool" -> MoveType.Bool
        "u8" -> MoveType.U8
        "u16" -> MoveType.U16
        "u32" -> MoveType.U32
        "u64" -> MoveType.U64
        "u128" -> MoveType.U128
        "u256" -> MoveType.U256
        "address" -> MoveType.Address
        "signer" -> MoveType.Signer
        "_" -> MoveType.Placeholder
        else -> error("Unsupported primitive Move type: $raw")
      }
    }

    val obj = value.jsonObject
    return when {
      "Datatype" in obj ->
        obj.requireObject("Datatype").let {
          MoveType.Datatype(
            module = parseModuleId(it.requireObject("module")),
            name = it.requireString("name"),
            typeArguments =
              it.requireArray("type_arguments").map { entry ->
                val arg = entry.jsonObject
                MoveTypeArgument(
                  phantom = arg.requireBoolean("phantom"),
                  argument = parseMoveType(arg.require("argument")),
                )
              },
          )
        }

      "vector" in obj -> MoveType.Vector(parseMoveType(obj.require("vector")))
      "Reference" in obj ->
        obj.requireArray("Reference").let { reference ->
          MoveType.Reference(
            mutable = reference[0].jsonPrimitive.booleanOrNull == true,
            inner = parseMoveType(reference[1]),
          )
        }

      "TypeParameter" in obj -> MoveType.IndexedTypeParameter(obj.requireInt("TypeParameter"))
      "NamedTypeParameter" in obj ->
        MoveType.NamedTypeParameter(obj.requireString("NamedTypeParameter"))
      "tuple" in obj -> MoveType.Tuple(obj.requireArray("tuple").map(::parseMoveType))
      "fun" in obj ->
        obj.requireArray("fun").let { fn ->
          MoveType.Function(
            parameters = fn[0].jsonArray.map(::parseMoveType),
            returns = parseMoveType(fn[1]),
          )
        }

      else -> error("Unsupported Move type payload: $obj")
    }
  }
}

private fun JsonObject.require(name: String): JsonElement = getValue(name)

private fun JsonObject.requireObject(name: String): JsonObject = require(name).jsonObject

private fun JsonObject.requireArray(name: String): JsonArray = require(name).jsonArray

private fun JsonObject.requireString(name: String): String = require(name).jsonPrimitive.content

private fun JsonObject.requireInt(name: String): Int =
  require(name).jsonPrimitive.content.toIntOrNull()
    ?: error("Expected an integer for $name, got ${require(name)}")

private fun JsonObject.requireULong(name: String): ULong =
  require(name).jsonPrimitive.content.toULongOrNull()
    ?: error("Expected an unsigned integer for $name, got ${require(name)}")

private fun JsonObject.requireBoolean(name: String): Boolean =
  require(name).jsonPrimitive.booleanOrNull ?: error("Expected a boolean for $name")

private fun JsonObject.optionalBoolean(name: String): Boolean? =
  this[name]?.jsonPrimitive?.booleanOrNull

private fun JsonObject.optionalString(name: String): String? {
  val value = this[name] ?: return null
  return if (value is JsonPrimitive && value.isString) value.content else null
}
