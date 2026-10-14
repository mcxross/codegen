package xyz.mcxross.codegen.sui

import xyz.mcxross.codegen.move.*

internal data class ModuleSummary(
  val id: ModuleId,
  val doc: String?,
  val functions: Map<String, FunctionSummary>,
  val structs: Map<String, StructSummary>,
  val enums: Map<String, EnumSummary>,
)

internal data class FunctionSummary(
  val index: ULong,
  val doc: String?,
  val visibility: MoveVisibility,
  val entry: Boolean,
  val macro: Boolean,
  val typeParameters: List<DatatypeParameter>,
  val parameters: List<ParameterSummary>,
  val returns: List<MoveType>,
)

internal data class StructSummary(
  val index: ULong,
  val doc: String?,
  val typeParameters: List<DatatypeParameter>,
  val fields: FieldsSummary,
  val definingAddress: String? = null,
)

internal data class EnumSummary(
  val index: ULong,
  val doc: String?,
  val typeParameters: List<DatatypeParameter>,
  val variants: Map<String, VariantSummary>,
  val definingAddress: String? = null,
)

internal data class VariantSummary(
  val index: ULong,
  val doc: String?,
  val fields: FieldsSummary,
)

internal data class FieldsSummary(
  val positionalFields: Boolean,
  val fields: Map<String, FieldSummary>,
)

internal data class FieldSummary(
  val index: ULong,
  val doc: String?,
  val type: MoveType,
)

internal data class ParameterSummary(val name: String?, val type: MoveType)
