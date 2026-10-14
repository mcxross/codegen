package xyz.mcxross.codegen.move

public data class ModuleId(val address: String, val name: String)

public enum class MoveVisibility {
  PUBLIC,
  FRIEND,
  PACKAGE,
  PRIVATE;

  public companion object {
    public fun fromRaw(value: String): MoveVisibility =
      when (value) {
        "Public" -> PUBLIC
        "Friend" -> FRIEND
        "Package" -> PACKAGE
        "Private" -> PRIVATE
        else -> error("Unsupported Move visibility: $value")
      }
  }
}

public data class DatatypeParameter(
  val phantom: Boolean,
  val name: String?,
)

public data class MoveTypeArgument(
  val phantom: Boolean,
  val argument: MoveType,
)

public sealed interface MoveType {
  public data object Bool : MoveType

  public data object U8 : MoveType

  public data object U16 : MoveType

  public data object U32 : MoveType

  public data object U64 : MoveType

  public data object U128 : MoveType

  public data object U256 : MoveType

  public data object I8 : MoveType

  public data object I16 : MoveType

  public data object I32 : MoveType

  public data object I64 : MoveType

  public data object I128 : MoveType

  public data object I256 : MoveType

  public data object Address : MoveType

  public data object Signer : MoveType

  public data object Placeholder : MoveType

  public data class Datatype(
    val module: ModuleId,
    val name: String,
    val typeArguments: List<MoveTypeArgument>,
  ) : MoveType

  public data class Vector(val elementType: MoveType) : MoveType

  public data class Reference(val mutable: Boolean, val inner: MoveType) : MoveType

  public data class IndexedTypeParameter(val index: Int) : MoveType

  public data class NamedTypeParameter(val name: String) : MoveType

  public data class Tuple(val elements: List<MoveType>) : MoveType

  public data class Function(val parameters: List<MoveType>, val returns: MoveType) : MoveType
}
