package xyz.mcxross.codegen.runtime.aptos

import kotlinx.serialization.json.*
import xyz.mcxross.kaptos.model.AccountAddress
import xyz.mcxross.kaptos.model.TypeTag
import xyz.mcxross.kaptos.move.MoveArgument

/**
 * Carries the resource type as well as the address; existence and ownership are checked by the VM.
 */
public data class AptosObject(
  public val address: AccountAddress,
  public val resourceType: TypeTag,
) {
  public fun argument(expectedResourceType: TypeTag): MoveArgument {
    require(resourceType == expectedResourceType) {
      "Object resource type $resourceType differs from $expectedResourceType"
    }
    return MoveArgument.Address(address)
  }

  public companion object {
    public fun decode(value: JsonElement, resourceType: TypeTag): AptosObject {
      val address =
        if (value is JsonObject) {
          require(value.keys == setOf("inner")) { "Expected an Object containing inner" }
          value.getValue("inner")
        } else value
      require(address.jsonPrimitive.isString) { "Expected an object address string" }
      return AptosObject(AccountAddress.fromString(address.jsonPrimitive.content), resourceType)
    }
  }
}

/** Unlike nullable Kotlin values, this represents Some(None) without losing a layer. */
public sealed interface MoveOption<out T> {
  public data object None : MoveOption<Nothing>

  public data class Some<T : Any>(public val value: T) : MoveOption<T>

  public companion object {
    public fun <T : Any> fromNullable(value: T?): MoveOption<T> =
      if (value == null) None else Some(value)
  }
}

public fun <T> MoveOption<T>.argument(encode: (T) -> MoveArgument): MoveArgument =
  when (this) {
    MoveOption.None -> MoveArgument.Option(null)
    is MoveOption.Some -> MoveArgument.Option(encode(value))
  }

public fun <T : Any> decodeMoveOption(
  value: JsonElement,
  decode: (JsonElement) -> T,
): MoveOption<T> {
  val objectValue = value.jsonObject
  require(objectValue.keys == setOf("vec")) { "Expected an Option containing vec" }
  val elements = objectValue.getValue("vec").jsonArray
  require(elements.size <= 1) { "Move Option cannot contain more than one value" }
  return if (elements.isEmpty()) MoveOption.None else MoveOption.Some(decode(elements.single()))
}

/** Generated callers supply fields in ABI order, never map iteration order. */
public fun structArgument(fields: List<MoveArgument>): MoveArgument =
  MoveArgument.PreSerialized(fields.flatMap { it.toBcs().asList() }.toByteArray())

public fun enumArgument(variantIndex: Int, fields: List<MoveArgument>): MoveArgument {
  require(variantIndex >= 0) { "Negative enum variant index" }
  var remaining = variantIndex
  val prefix = mutableListOf<Byte>()
  do {
    val byte = remaining and 127
    remaining = remaining ushr 7
    prefix += (byte or if (remaining == 0) 0 else 128).toByte()
  } while (remaining != 0)
  return MoveArgument.PreSerialized(prefix.toByteArray() + structArgument(fields).toBcs())
}
