package xyz.mcxross.codegen.runtime.aptos

import kotlin.coroutines.cancellation.CancellationException
import xyz.mcxross.kaptos.model.AptosError
import xyz.mcxross.kaptos.model.AptosResult
import xyz.mcxross.kaptos.model.TransactionPayload
import xyz.mcxross.kaptos.model.TypeTag
import xyz.mcxross.kaptos.move.MoveArgument
import xyz.mcxross.kaptos.view.MoveViewResult
import xyz.mcxross.kaptos.view.ViewService

/** A payload builder. The caller owns signers, gas, signing, and submission. */
public class EntryCall(
  public val function: String,
  public val typeArguments: List<TypeTag>,
  public val arguments: List<MoveArgument>,
  public val requiredSigners: Int,
) {
  public fun payload(): TransactionPayload.EntryFunction =
    TransactionPayload.entryFunction(function, typeArguments, arguments)
}

/** A typed view request executed by a caller-supplied Kaptos service. */
public class ViewRequest<T>(
  public val function: String,
  public val typeArguments: List<TypeTag>,
  public val arguments: List<MoveArgument>,
  private val decode: (MoveViewResult) -> T,
) {
  public suspend fun execute(service: ViewService): AptosResult<T> =
    when (val result = service.call(function, typeArguments, arguments)) {
      is AptosResult.Success ->
        try {
          AptosResult.Success(decode(result.value))
        } catch (error: Exception) {
          if (error is CancellationException) throw error
          AptosResult.Failure(
            AptosError.Serialization("Cannot decode view result for $function", error)
          )
        }
      is AptosResult.Failure -> result
    }
}

public data class AptosFieldDescriptor(public val name: String, public val type: String)

public data class AptosStructDescriptor(
  public val address: String,
  public val module: String,
  public val name: String,
  public val fields: List<AptosFieldDescriptor>,
)

/** Variant order and field order follow the on-chain ABI and determine BCS layout. */
public data class AptosVariantDescriptor(
  public val name: String,
  public val fields: List<AptosFieldDescriptor>,
)

public data class AptosEnumDescriptor(
  public val address: String,
  public val module: String,
  public val name: String,
  public val variants: List<AptosVariantDescriptor>,
)
