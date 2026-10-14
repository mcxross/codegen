import com.acme.generated.aptos.counter.CounterModule
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import xyz.mcxross.kaptos.model.AccountAddress
import xyz.mcxross.kaptos.model.AptosResult
import xyz.mcxross.kaptos.model.TypeTag
import xyz.mcxross.kaptos.move.MoveArgument
import xyz.mcxross.kaptos.view.MoveViewResult
import xyz.mcxross.kaptos.view.ViewService

class GeneratedClientBehaviorTest {
  @Test
  fun entryArgumentsPreserveSignerAndContainerSemantics() {
    val call = CounterModule.batchSetNullable(listOf(1uL, 42uL), 7u)
    assertEquals("0x42::counter::batch_set", call.function)
    assertEquals(1, call.requiredSigners)
    assertEquals(
      listOf(
        MoveArgument.Vector(listOf(MoveArgument.U64(1uL), MoveArgument.U64(42uL))),
        MoveArgument.Option(MoveArgument.U8(7u)),
      ),
      call.arguments,
    )
  }

  @Test
  fun viewDecodesVectorAndReportsMalformedResults() {
    val request = CounterModule.history(AccountAddress.fromString("0x1"))
    val values = JsonArray(listOf(JsonPrimitive("1"), JsonPrimitive("42")))
    val success = runImmediate { request.execute(FakeViewService(listOf(values))) }
    assertEquals(listOf(1uL, 42uL), assertIs<AptosResult.Success<List<ULong>>>(success).value)

    val malformed = runImmediate {
      request.execute(FakeViewService(listOf(JsonPrimitive("not-an-array"))))
    }
    assertIs<AptosResult.Failure>(malformed)
  }
}

private class FakeViewService(private val values: List<JsonElement>) : ViewService {
  override suspend fun call(
    function: String,
    typeArguments: List<TypeTag>,
    arguments: List<MoveArgument>,
    ledgerVersion: ULong?,
  ): AptosResult<MoveViewResult> = AptosResult.Success(MoveViewResult(values))

  override suspend fun callRaw(
    function: String,
    typeArguments: List<String>,
    arguments: List<JsonElement>,
    ledgerVersion: ULong?,
  ): AptosResult<MoveViewResult> = AptosResult.Success(MoveViewResult(values))
}

private fun <T> runImmediate(block: suspend () -> T): T {
  var result: Result<T>? = null
  block.startCoroutine(
    object : Continuation<T> {
      override val context = EmptyCoroutineContext

      override fun resumeWith(value: Result<T>) {
        result = value
      }
    }
  )
  return requireNotNull(result) { "Test coroutine suspended unexpectedly" }.getOrThrow()
}
