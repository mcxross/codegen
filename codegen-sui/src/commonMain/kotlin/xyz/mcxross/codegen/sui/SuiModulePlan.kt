package xyz.mcxross.codegen.sui

import xyz.mcxross.codegen.move.*

internal enum class GeneratedParameterSource {
  USER,
  TX_CONTEXT,
  CLOCK,
  SYSTEM,
  RANDOM,
  DENY_LIST,
}

internal const val MOVE_STDLIB_ADDRESS =
  "0x0000000000000000000000000000000000000000000000000000000000000001"
internal const val SUI_FRAMEWORK_ADDRESS =
  "0x0000000000000000000000000000000000000000000000000000000000000002"
internal const val SUI_SYSTEM_ADDRESS =
  "0x0000000000000000000000000000000000000000000000000000000000000003"

/** The chain rules for one Sui module, shared by the Kotlin and Swift renderers. */
internal class SuiModulePlan(
  private val config: SuiRenderConfig,
  resolvedPackage: ResolvedPackage,
  val module: ModuleFile,
) {
  val packageId: String = resolvedPackage.config.packageId

  private val resolvedAddressMappings: Map<String, String> =
    resolvedPackage.addressMappings.mapValues { (_, value) -> canonicalAddress(value) }

  fun resolveAddress(value: String): String =
    resolvedAddressMappings[value] ?: canonicalAddress(value)

  val sortedStructs: List<Pair<String, StructSummary>> =
    module.summary.structs.entries.sortedBy { it.key }.map { it.key to it.value }

  val sortedEnums: List<Pair<String, EnumSummary>> =
    module.summary.enums.entries.sortedBy { it.key }.map { it.key to it.value }

  val sortedFunctions: List<Pair<String, FunctionSummary>> =
    module.summary.functions.entries
      .sortedBy { it.key }
      .filter { (_, summary) -> shouldGenerateFunction(summary) }
      .map { it.key to it.value }

  fun userParameters(summary: FunctionSummary): List<ParameterSummary> =
    summary.parameters.filter { parameterSource(it.type) == GeneratedParameterSource.USER }

  fun hasNullableForm(userParameters: List<ParameterSummary>): Boolean =
    userParameters.any { containsOption(it.type) } &&
      userParameters.none { containsObjectUid(it.type) }

  /** A UID can only come from an earlier command, so it rules out the plain-value form. */
  fun hasValueForm(userParameters: List<ParameterSummary>): Boolean =
    userParameters.isNotEmpty() && userParameters.none { containsObjectUid(it.type) }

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

  fun parameterSource(type: MoveType): GeneratedParameterSource {
    val unwrapped =
      when (type) {
        is MoveType.Reference -> type.inner
        else -> type
      }

    if (unwrapped is MoveType.Datatype) {
      val address = resolveAddress(unwrapped.module.address)
      if (address == SUI_FRAMEWORK_ADDRESS) {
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
        address == SUI_SYSTEM_ADDRESS &&
          unwrapped.module.name == "sui_system" &&
          unwrapped.name == "SuiSystemState"
      ) {
        return GeneratedParameterSource.SYSTEM
      }
    }

    return GeneratedParameterSource.USER
  }

  fun typeParameterNames(parameters: List<DatatypeParameter>): List<String> =
    parameters.mapIndexed { index, parameter -> parameter.name ?: "T$index" }

  fun containsOption(type: MoveType): Boolean =
    when (type) {
      is MoveType.Datatype ->
        isOptionType(type) || type.typeArguments.any { containsOption(it.argument) }
      is MoveType.Vector -> containsOption(type.elementType)
      is MoveType.Reference -> containsOption(type.inner)
      else -> false
    }

  fun isStringType(type: MoveType.Datatype): Boolean {
    val address = resolveAddress(type.module.address)
    return address == MOVE_STDLIB_ADDRESS &&
      (type.module.name == "string" || type.module.name == "ascii") &&
      type.name == "String"
  }

  fun isOptionType(type: MoveType.Datatype): Boolean {
    val address = resolveAddress(type.module.address)
    return address == MOVE_STDLIB_ADDRESS &&
      type.module.name == "option" &&
      type.name == "Option" &&
      type.typeArguments.size == 1
  }

  fun isObjectIdType(type: MoveType.Datatype): Boolean {
    val address = resolveAddress(type.module.address)
    return address == SUI_FRAMEWORK_ADDRESS &&
      type.module.name == "object" &&
      (type.name == "ID" || type.name == "UID")
  }

  fun isObjectUidType(type: MoveType.Datatype): Boolean =
    resolveAddress(type.module.address) == SUI_FRAMEWORK_ADDRESS &&
      type.module.name == "object" &&
      type.name == "UID"

  fun containsObjectUid(type: MoveType): Boolean =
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
