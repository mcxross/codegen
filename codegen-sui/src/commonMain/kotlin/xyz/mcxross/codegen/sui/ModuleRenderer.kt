package xyz.mcxross.codegen.sui

import xyz.mcxross.codegen.core.*
import xyz.mcxross.codegen.move.*

private enum class GeneratedParameterSource {
  USER,
  TX_CONTEXT,
  CLOCK,
  SYSTEM,
  RANDOM,
  DENY_LIST,
}

internal class ModuleRenderer(
  private val config: SuiRenderConfig,
  private val resolvedPackage: ResolvedPackage,
  private val module: ModuleFile,
  private val packageName: String,
  private val runtimePackage: String,
  private val objectName: String,
) {
  private val resolvedAddressMappings: Map<String, String> =
    resolvedPackage.addressMappings.mapValues { (_, value) -> canonicalAddress(value) }

  private val addressCache: Set<String> = resolvedAddressMappings.values.toSet()

  private fun resolveAddress(value: String): String =
    resolvedAddressMappings[value] ?: canonicalAddress(value)

  private val sortedStructs: List<Pair<String, StructSummary>> =
    module.summary.structs.entries.sortedBy { it.key }.map { it.key to it.value }

  private val sortedEnums: List<Pair<String, EnumSummary>> =
    module.summary.enums.entries.sortedBy { it.key }.map { it.key to it.value }

  private val sortedFunctions: List<Pair<String, FunctionSummary>> =
    module.summary.functions.entries
      .sortedBy { it.key }
      .filter { (_, summary) -> shouldGenerateFunction(summary) }
      .map { it.key to it.value }

  fun render(): String {
    val estimatedSize =
      (sortedStructs.size * 100 + sortedEnums.size * 80 + sortedFunctions.size * 150) * 2
    val writer = KotlinWriter(initialCapacity = estimatedSize)
    writer.line("@file:OptIn(kotlin.ExperimentalUnsignedTypes::class)")
    writer.line("package $packageName")
    writer.line()
    writer.line("import $runtimePackage.MoveEnumDescriptor")
    writer.line("import $runtimePackage.MoveFieldDescriptor")
    writer.line("import $runtimePackage.MoveFunctionDescriptor")
    writer.line("import $runtimePackage.MoveInput")
    writer.line("import $runtimePackage.MoveOption")
    writer.line("import $runtimePackage.MoveParameterDescriptor")
    writer.line("import $runtimePackage.MoveParameterSource")
    writer.line("import $runtimePackage.MoveStructDescriptor")
    writer.line("import $runtimePackage.MoveType")
    writer.line("import $runtimePackage.MoveTypeArgument")
    writer.line("import $runtimePackage.MoveVariantDescriptor")
    writer.line("import $runtimePackage.MoveVisibility")
    writer.line("import $runtimePackage.buildMoveCall")
    writer.line("import xyz.mcxross.ksui.core.ptb.Argument")
    writer.line("import xyz.mcxross.ksui.core.ptb.PtbDsl")
    writer.line()

    writer.raw(kdoc(module.summary.doc))
    writer.line("public object $objectName {")
    writer.indented {
      line("public const val DEFAULT_PACKAGE: String = ${quote(resolvedPackage.config.packageId)}")
      line("public const val MODULE_NAME: String = ${quote(module.moduleName)}")
      line()
      renderTypes(this)
      line()
      renderFunctions(this)
    }
    writer.line("}")
    return writer.toString()
  }

  private fun renderTypes(writer: KotlinWriter) {
    writer.line("public object Types {")
    writer.indented {
      sortedStructs.forEach { (name, summary) ->
        raw(kdoc(summary.doc, "    "))
        line("public val ${safeIdentifier(name)}: MoveStructDescriptor =")
        indented {
          line("MoveStructDescriptor(")
          indented {
            line(
              "address = ${quote(summary.definingAddress ?: resolveAddress(module.summary.id.address))},"
            )
            line("module = ${quote(module.summary.id.name)},")
            line("name = ${quote(name)},")
            line("typeParameters = ${renderTypeParameterNames(summary.typeParameters)},")
            line("fields = listOf(")
            indented {
              summary.fields.fields.entries
                .sortedBy { it.value.index }
                .forEach { (fieldName, field) ->
                  line(
                    "MoveFieldDescriptor(name = ${quote(fieldName)}, type = ${renderMoveType(field.type)}, doc = ${renderNullableString(field.doc)}),"
                  )
                }
            }
            line("),")
            line("doc = ${renderNullableString(summary.doc)},")
          }
          line(")")
        }
        line()
      }

      sortedEnums.forEach { (name, summary) ->
        raw(kdoc(summary.doc, "    "))
        line("public val ${safeIdentifier(name)}: MoveEnumDescriptor =")
        indented {
          line("MoveEnumDescriptor(")
          indented {
            line(
              "address = ${quote(summary.definingAddress ?: resolveAddress(module.summary.id.address))},"
            )
            line("module = ${quote(module.summary.id.name)},")
            line("name = ${quote(name)},")
            line("typeParameters = ${renderTypeParameterNames(summary.typeParameters)},")
            line("variants = listOf(")
            indented {
              summary.variants.entries
                .sortedBy { it.value.index }
                .forEach { (variantName, variant) ->
                  line(
                    "MoveVariantDescriptor(name = ${quote(variantName)}, fields = listOf(${variant.fields.fields.entries.sortedBy { it.value.index }.joinToString(", ") { (fieldName, field) -> "MoveFieldDescriptor(name = ${quote(fieldName)}, type = ${renderMoveType(field.type)}, doc = ${renderNullableString(field.doc)})" }}), doc = ${renderNullableString(variant.doc)}),"
                  )
                }
            }
            line("),")
            line("doc = ${renderNullableString(summary.doc)},")
          }
          line(")")
        }
        line()
      }
    }
    writer.line("}")
  }

  private fun renderFunctions(writer: KotlinWriter) {
    writer.line("public object Functions {")
    writer.indented {
      sortedFunctions.forEach { (name, summary) ->
        raw(kdoc(summary.doc, "    "))
        line("public val ${safeIdentifier(snakeToCamel(name))}: MoveFunctionDescriptor =")
        indented {
          line("MoveFunctionDescriptor(")
          indented {
            line("module = MODULE_NAME,")
            line("name = ${quote(name)},")
            line("visibility = MoveVisibility.${summary.visibility.name},")
            line("entry = ${summary.entry},")
            line("typeParameters = ${renderFunctionTypeParameters(summary.typeParameters)},")
            line("parameters = listOf(")
            indented {
              summary.parameters.forEach { parameter ->
                line(
                  "MoveParameterDescriptor(name = ${renderNullableString(parameter.name)}, type = ${renderMoveType(parameter.type)}, source = MoveParameterSource.${parameterSource(parameter.type).name}),"
                )
              }
            }
            line("),")
            line("returns = listOf(${summary.returns.joinToString(", ") { renderMoveType(it) }}),")
            line("doc = ${renderNullableString(summary.doc)},")
          }
          line(")")
        }
        line()
      }
    }
    writer.line("}")
    writer.line()

    sortedFunctions.forEach { (name, summary) ->
      val functionName = safeIdentifier(snakeToCamel(name))
      val userParameters =
        summary.parameters.filter { parameterSource(it.type) == GeneratedParameterSource.USER }
      val wrapperParameters = userParameters.mapIndexed { index, parameter ->
        val rawType = renderRawType(parameter.type)
        val parameterName = renderedParameterName(parameter.name, index)
        "$parameterName: MoveInput<$rawType>"
      }

      val rawParameters = userParameters.mapIndexed { index, parameter ->
        val rawType = renderRawType(parameter.type)
        val parameterName = renderedParameterName(parameter.name, index)
        "$parameterName: $rawType"
      }

      val typeArgumentsParameter =
        if (summary.typeParameters.isEmpty()) {
          ""
        } else {
          "typeArguments: List<String>, "
        }

      writer.raw(kdoc(summary.doc))
      writer.line(
        "public fun $functionName(dsl: PtbDsl, ${typeArgumentsParameter}${wrapperParameters.joinToString(", ")}${if (wrapperParameters.isNotEmpty()) ", " else ""}packageId: String = DEFAULT_PACKAGE): Argument.Result ="
      )
      writer.indented {
        val inputArguments = userParameters.mapIndexed { index, parameter ->
          renderedParameterName(parameter.name, index)
        }
        line(
          "buildMoveCall(dsl = dsl, packageId = packageId, function = Functions.$functionName, inputs = listOf(${inputArguments.joinToString(", ")}), typeArgumentStrings = ${if (summary.typeParameters.isEmpty()) "emptyList()" else "typeArguments"})"
        )
      }
      writer.line()

      if (
        userParameters.any { containsOption(it.type) } &&
          userParameters.none { containsObjectUid(it.type) }
      ) {
        val nullable = runCatching {
          userParameters.mapIndexed { index, parameter ->
            "${renderedParameterName(parameter.name, index)}: ${renderNullableType(parameter.type)}"
          }
        }
          .getOrNull()
        if (nullable != null) {
          val convenience = safeIdentifier(snakeToCamel(name) + "Nullable")
          require(sortedFunctions.none { safeIdentifier(snakeToCamel(it.first)) == convenience }) {
            "Sui nullable helper collision: $convenience"
          }
          val converted = userParameters.mapIndexed { index, parameter ->
            fromNullable(parameter.type, renderedParameterName(parameter.name, index))
          }
          writer.line(
            "public fun $convenience(dsl: PtbDsl, $typeArgumentsParameter${nullable.joinToString(", ")}, packageId: String = DEFAULT_PACKAGE): Argument.Result ="
          )
          writer.indented {
            line(
              "$functionName(dsl, ${if (summary.typeParameters.isEmpty()) "" else "typeArguments, "}${converted.joinToString(", ")}, packageId)"
            )
          }
        }
      }

      if (rawParameters.isNotEmpty() && userParameters.none { containsObjectUid(it.type) }) {
        writer.line(
          "public fun $functionName(dsl: PtbDsl, ${typeArgumentsParameter}${rawParameters.joinToString(", ")}${if (rawParameters.isNotEmpty()) ", " else ""}packageId: String = DEFAULT_PACKAGE): Argument.Result ="
        )
        writer.indented {
          val wrappedInputs = userParameters.mapIndexed { index, parameter ->
            "MoveInput.Value(${renderedParameterName(parameter.name, index)})"
          }
          line(
            "$functionName(dsl = dsl, ${if (summary.typeParameters.isNotEmpty()) "typeArguments = typeArguments, " else ""}${wrappedInputs.joinToString(", ")}${if (wrappedInputs.isNotEmpty()) ", " else ""}packageId = packageId)"
          )
        }
        writer.line()
      }
    }
  }

  private fun shouldGenerateFunction(summary: FunctionSummary): Boolean {
    if (summary.macro) {
      return false
    }
    return when (summary.visibility) {
      MoveVisibility.PUBLIC -> true
      MoveVisibility.FRIEND,
      MoveVisibility.PACKAGE,
      MoveVisibility.PRIVATE ->
        when (config.privateFunctions) {
          PrivateFunctionMode.NONE -> false
          PrivateFunctionMode.ENTRY -> summary.entry
          PrivateFunctionMode.ALL -> true
        }
    }
  }

  private fun parameterSource(type: MoveType): GeneratedParameterSource {
    val unwrapped =
      when (type) {
        is MoveType.Reference -> type.inner
        else -> type
      }

    if (unwrapped is MoveType.Datatype) {
      val address = resolveAddress(unwrapped.module.address)
      if (address == "0x0000000000000000000000000000000000000000000000000000000000000002") {
        if (unwrapped.module.name == "tx_context" && unwrapped.name == "TxContext") {
          return GeneratedParameterSource.TX_CONTEXT
        }
        if (unwrapped.module.name == "clock" && unwrapped.name == "Clock") {
          return GeneratedParameterSource.CLOCK
        }
        if (unwrapped.module.name == "random" && unwrapped.name == "Random") {
          return GeneratedParameterSource.RANDOM
        }
        if (unwrapped.module.name == "deny_list" && unwrapped.name == "DenyList") {
          return GeneratedParameterSource.DENY_LIST
        }
      }
      if (
        address == "0x0000000000000000000000000000000000000000000000000000000000000003" &&
          unwrapped.module.name == "sui_system" &&
          unwrapped.name == "SuiSystemState"
      ) {
        return GeneratedParameterSource.SYSTEM
      }
    }

    return GeneratedParameterSource.USER
  }

  private fun renderFunctionTypeParameters(parameters: List<DatatypeParameter>): String =
    parameters
      .mapIndexed { index, parameter -> parameter.name ?: "T$index" }
      .joinToString(prefix = "listOf(", postfix = ")") { quote(it) }

  private fun renderTypeParameterNames(parameters: List<DatatypeParameter>): String =
    parameters
      .mapIndexed { index, parameter ->
        (parameter.name ?: "T$index").let(::quote)
      }
      .joinToString(prefix = "listOf(", postfix = ")")

  private fun renderNullableString(value: String?): String = value?.let(::quote) ?: "null"

  private fun renderedParameterName(name: String?, index: Int): String =
    safeIdentifier(snakeToCamel(name ?: "arg$index"))

  private fun renderRawType(type: MoveType): String =
    when (type) {
      MoveType.I8,
      MoveType.I16,
      MoveType.I32,
      MoveType.I64,
      MoveType.I128,
      MoveType.I256 ->
        throw IllegalArgumentException("Signed integer types are not supported by the Sui backend")
      MoveType.Bool -> "Boolean"
      MoveType.U8 -> "UByte"
      MoveType.U16 -> "UShort"
      MoveType.U32 -> "UInt"
      MoveType.U64 -> "ULong"
      MoveType.U128 -> "UByteArray"
      MoveType.U256 -> "UByteArray"
      MoveType.Address -> "String"
      MoveType.Signer -> "String"
      MoveType.Placeholder -> "Any?"
      is MoveType.Reference -> renderRawType(type.inner)
      is MoveType.Vector -> "List<${renderRawType(type.elementType)}>"
      is MoveType.Datatype ->
        when {
          isStringType(type) -> "String"
          isOptionType(type) -> "MoveOption<${renderRawType(type.typeArguments.single().argument)}>"
          isObjectUidType(type) -> "Nothing"
          isObjectIdType(type) -> "String"
          else -> "String"
        }

      is MoveType.IndexedTypeParameter,
      is MoveType.NamedTypeParameter,
      is MoveType.Tuple,
      is MoveType.Function -> "Any?"
    }

  private fun containsOption(type: MoveType): Boolean =
    when (type) {
      is MoveType.Datatype ->
        isOptionType(type) || type.typeArguments.any { containsOption(it.argument) }
      is MoveType.Vector -> containsOption(type.elementType)
      is MoveType.Reference -> containsOption(type.inner)
      else -> false
    }

  private fun renderNullableType(type: MoveType): String =
    when {
      type is MoveType.Datatype && isOptionType(type) -> {
        val inner = type.typeArguments.single().argument
        require(!(inner is MoveType.Datatype && isOptionType(inner))) {
          "Nested options require MoveOption"
        }
        "${renderNullableType(inner).removeSuffix("?")}?"
      }
      type is MoveType.Vector -> "List<${renderNullableType(type.elementType)}>"
      type is MoveType.Reference -> renderNullableType(type.inner)
      else -> renderRawType(type)
    }

  private fun fromNullable(type: MoveType, value: String): String =
    when {
      type is MoveType.Datatype && isOptionType(type) ->
        "$value?.let { element -> MoveOption.Some(${fromNullable(type.typeArguments.single().argument, "element")}) } ?: MoveOption.None"
      type is MoveType.Vector && containsOption(type.elementType) ->
        "$value.map { element -> ${fromNullable(type.elementType, "element")} }"
      type is MoveType.Reference -> fromNullable(type.inner, value)
      else -> value
    }

  private fun renderMoveType(type: MoveType): String =
    when (type) {
      MoveType.I8,
      MoveType.I16,
      MoveType.I32,
      MoveType.I64,
      MoveType.I128,
      MoveType.I256 ->
        throw IllegalArgumentException("Signed integer types are not supported by the Sui backend")
      MoveType.Bool -> "MoveType.Bool"
      MoveType.U8 -> "MoveType.U8"
      MoveType.U16 -> "MoveType.U16"
      MoveType.U32 -> "MoveType.U32"
      MoveType.U64 -> "MoveType.U64"
      MoveType.U128 -> "MoveType.U128"
      MoveType.U256 -> "MoveType.U256"
      MoveType.Address -> "MoveType.Address"
      MoveType.Signer -> "MoveType.Signer"
      MoveType.Placeholder -> "MoveType.Placeholder"
      is MoveType.Vector -> "MoveType.Vector(${renderMoveType(type.elementType)})"
      is MoveType.Reference ->
        "MoveType.Reference(mutable = ${type.mutable}, inner = ${renderMoveType(type.inner)})"
      is MoveType.IndexedTypeParameter -> "MoveType.IndexedTypeParameter(${type.index})"
      is MoveType.NamedTypeParameter -> "MoveType.NamedTypeParameter(${quote(type.name)})"
      is MoveType.Datatype ->
        "MoveType.Datatype(address = ${quote(resolveAddress(type.module.address))}, module = ${quote(type.module.name)}, name = ${quote(type.name)}, typeArguments = listOf(${type.typeArguments.joinToString(", ") { argument -> "MoveTypeArgument(phantom = ${argument.phantom}, argument = ${renderMoveType(argument.argument)})" }}))"

      is MoveType.Tuple -> "MoveType.NamedTypeParameter(${quote(type.toString())})"
      is MoveType.Function -> "MoveType.NamedTypeParameter(${quote(type.toString())})"
    }

  private fun isStringType(type: MoveType.Datatype): Boolean {
    val address = resolveAddress(type.module.address)
    return address == "0x0000000000000000000000000000000000000000000000000000000000000001" &&
      (type.module.name == "string" || type.module.name == "ascii") &&
      type.name == "String"
  }

  private fun isOptionType(type: MoveType.Datatype): Boolean {
    val address = resolveAddress(type.module.address)
    return address == "0x0000000000000000000000000000000000000000000000000000000000000001" &&
      type.module.name == "option" &&
      type.name == "Option" &&
      type.typeArguments.size == 1
  }

  private fun isObjectIdType(type: MoveType.Datatype): Boolean {
    val address = resolveAddress(type.module.address)
    return address == "0x0000000000000000000000000000000000000000000000000000000000000002" &&
      type.module.name == "object" &&
      (type.name == "ID" || type.name == "UID")
  }

  private fun isObjectUidType(type: MoveType.Datatype): Boolean =
    resolveAddress(type.module.address) ==
      "0x0000000000000000000000000000000000000000000000000000000000000002" &&
      type.module.name == "object" &&
      type.name == "UID"

  private fun containsObjectUid(type: MoveType): Boolean =
    when (type) {
      is MoveType.Reference -> containsObjectUid(type.inner)
      is MoveType.Vector -> containsObjectUid(type.elementType)
      is MoveType.Datatype ->
        isObjectUidType(type) || type.typeArguments.any { containsObjectUid(it.argument) }
      else -> false
    }
}

private fun canonicalAddress(value: String): String {
  val cleaned = value.removePrefix("0x")
  val padded = cleaned.padStart(64, '0')
  return "0x$padded"
}
