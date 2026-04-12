package xyz.mcxross.codegen

data class ModuleId(val address: String, val name: String)

enum class MoveVisibility {
  PUBLIC,
  FRIEND,
  PACKAGE,
  PRIVATE,
  ;

  companion object {
    fun fromRaw(value: String): MoveVisibility =
      when (value) {
        "Public" -> PUBLIC
        "Friend" -> FRIEND
        "Package" -> PACKAGE
        "Private" -> PRIVATE
        else -> error("Unsupported Move visibility: $value")
      }
  }
}

data class ModuleSummary(
  val id: ModuleId,
  val doc: String?,
  val functions: Map<String, FunctionSummary>,
  val structs: Map<String, StructSummary>,
  val enums: Map<String, EnumSummary>,
)

data class FunctionSummary(
  val index: ULong,
  val doc: String?,
  val visibility: MoveVisibility,
  val entry: Boolean,
  val macro: Boolean,
  val typeParameters: List<DatatypeParameter>,
  val parameters: List<ParameterSummary>,
  val returns: List<MoveType>,
)

data class StructSummary(
  val index: ULong,
  val doc: String?,
  val typeParameters: List<DatatypeParameter>,
  val fields: FieldsSummary,
)

data class EnumSummary(
  val index: ULong,
  val doc: String?,
  val typeParameters: List<DatatypeParameter>,
  val variants: Map<String, VariantSummary>,
)

data class VariantSummary(
  val index: ULong,
  val doc: String?,
  val fields: FieldsSummary,
)

data class FieldsSummary(
  val positionalFields: Boolean,
  val fields: Map<String, FieldSummary>,
)

data class FieldSummary(
  val index: ULong,
  val doc: String?,
  val type: MoveType,
)

data class ParameterSummary(val name: String?, val type: MoveType)

data class DatatypeParameter(
  val phantom: Boolean,
  val name: String?,
)

data class MoveTypeArgument(
  val phantom: Boolean,
  val argument: MoveType,
)

sealed interface MoveType {
  data object Bool : MoveType

  data object U8 : MoveType

  data object U16 : MoveType

  data object U32 : MoveType

  data object U64 : MoveType

  data object U128 : MoveType

  data object U256 : MoveType

  data object Address : MoveType

  data object Signer : MoveType

  data object Placeholder : MoveType

  data class Datatype(
    val module: ModuleId,
    val name: String,
    val typeArguments: List<MoveTypeArgument>,
  ) : MoveType

  data class Vector(val elementType: MoveType) : MoveType

  data class Reference(val mutable: Boolean, val inner: MoveType) : MoveType

  data class IndexedTypeParameter(val index: Int) : MoveType

  data class NamedTypeParameter(val name: String) : MoveType

  data class Tuple(val elements: List<MoveType>) : MoveType

  data class Function(val parameters: List<MoveType>, val returns: MoveType) : MoveType
}
