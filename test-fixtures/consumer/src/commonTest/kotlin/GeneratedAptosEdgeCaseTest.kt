import com.acme.generated.aptos.edge_cases.EdgeCasesModule
import kotlin.coroutines.*
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.*
import kotlinx.serialization.json.*
import xyz.mcxross.codegen.runtime.aptos.*
import xyz.mcxross.codegen.runtime.aptos.MoveOption
import xyz.mcxross.kaptos.model.*
import xyz.mcxross.kaptos.move.MoveArgument
import xyz.mcxross.kaptos.view.*

private const val MAX128 = "340282366920938463463374607431768211455"
private const val MAX256 =
  "115792089237316195423570985008687907853269984665640564039457584007913129639935"

class GeneratedAptosEdgeCaseTest {
  @Test
  fun everySupportedArgumentHasIndependentBcsBytes() {
    val call =
      EdgeCasesModule.encodeAllNullable(
        true,
        255u,
        65535u,
        UInt.MAX_VALUE,
        ULong.MAX_VALUE,
        MAX128,
        MAX256,
        AccountAddress.fromString("0x1"),
        "A😀",
        listOf(0u, 255u),
        listOf(emptyList(), listOf(1uL, ULong.MAX_VALUE)),
        42uL,
        listOf(null, 7u),
        emptyList(),
      )
    val expected =
      listOf(
        byteArrayOf(1),
        byteArrayOf(-1),
        ByteArray(2) { -1 },
        ByteArray(4) { -1 },
        ByteArray(8) { -1 },
        ByteArray(16) { -1 },
        ByteArray(32) { -1 },
        ByteArray(32).also { it[31] = 1 },
        byteArrayOf(5, 65, -16, -97, -104, -128),
        byteArrayOf(2, 0, -1),
        byteArrayOf(2, 0, 2, 1) + ByteArray(7) + ByteArray(8) { -1 },
        byteArrayOf(1, 42) + ByteArray(7),
        byteArrayOf(2, 0, 1, 7),
        byteArrayOf(1, 0),
      )
    assertEquals(1, call.requiredSigners)
    assertEquals(expected.size, call.arguments.size)
    expected.zip(call.arguments).forEach { (bytes, argument) ->
      assertContentEquals(bytes, argument.toBcs())
    }
    // Full payload envelope: EntryFunction variant, module ID, function, type tags, length-prefixed
    // BCS args.
    val envelope =
      byteArrayOf(2) +
        ByteArray(32).also { it[31] = 0x42 } +
        bcsBytes("edge_cases".encodeToByteArray()) +
        bcsBytes("encode_all".encodeToByteArray()) +
        byteArrayOf(0, 14) +
        expected.flatMap { bcsBytes(it).toList() }.toByteArray()
    assertContentEquals(envelope, call.payload().toBcs())
  }

  @Test
  fun vectorLengthPrefixesAndOptionEmptyVersusNoneAreDistinct() {
    for ((size, prefix) in
      listOf(
        127 to byteArrayOf(127),
        128 to byteArrayOf(-128, 1),
        16384 to byteArrayOf(-128, -128, 1),
      )) {
      val call =
        conformance.aptos.managed_coin.ManagedCoinModule.initialize(
          listOf(TypeTagU8),
          List(size) { 1u },
          emptyList(),
          0u,
          false,
        )
      assertContentEquals(prefix + ByteArray(size) { 1 }, call.arguments[0].toBcs())
    }
    assertContentEquals(byteArrayOf(0), MoveArgument.Option(null).toBcs())
    assertContentEquals(
      byteArrayOf(1, 0),
      MoveArgument.Option(MoveArgument.Vector(emptyList())).toBcs(),
    )
  }

  @Test
  fun signerCountsAndGenericArityArePreserved() {
    val call = EdgeCasesModule.twoSigners(9uL)
    assertEquals(2, call.requiredSigners)
    assertEquals(listOf(MoveArgument.U64(9uL)), call.arguments)
    assertEquals(1, EdgeCasesModule.genericCall(listOf(TypeTagU64)).requiredSigners)
    assertFailsWith<IllegalArgumentException> { EdgeCasesModule.genericCall(emptyList()) }
    assertFailsWith<IllegalArgumentException> {
      EdgeCasesModule.genericCall(listOf(TypeTagU8, TypeTagU64))
    }
  }

  @Test
  fun wideInputsRejectNegativeMalformedAndOverflowValues() {
    for (value in listOf("", "-1", "1.0", "1e3", "340282366920938463463374607431768211456")) {
      assertFailsWith<IllegalArgumentException> { MoveArgument.U128(value) }
    }
    assertFailsWith<IllegalArgumentException> { MoveArgument.U256(MAX256 + "0") }
  }

  @Test
  fun viewsDecodeBoundaryValuesAndNestedContainers() {
    assertEquals(UByte.MAX_VALUE, success(EdgeCasesModule.readU8(), JsonPrimitive(255)))
    assertEquals(UShort.MAX_VALUE, success(EdgeCasesModule.readU16(), JsonPrimitive(65535)))
    assertEquals(UInt.MAX_VALUE, success(EdgeCasesModule.readU32(), JsonPrimitive("4294967295")))
    assertEquals(
      ULong.MAX_VALUE,
      success(EdgeCasesModule.readU64(), JsonPrimitive("18446744073709551615")),
    )
    assertEquals(MAX128, success(EdgeCasesModule.readU128(), JsonPrimitive(MAX128)))
    assertEquals(MAX256, success(EdgeCasesModule.readU256(), JsonPrimitive(MAX256)))
    assertEquals(false, success(EdgeCasesModule.readBool(), JsonPrimitive(false)))
    assertEquals("A😀", success(EdgeCasesModule.readText(), JsonPrimitive("A😀")))
    assertEquals(
      AccountAddress.fromString("0x1"),
      success(EdgeCasesModule.readAddress(), JsonPrimitive("0x1")),
    )
    assertEquals(
      listOf(emptyList(), listOf(0uL, ULong.MAX_VALUE)),
      success(
        EdgeCasesModule.readMatrix(),
        Json.parseToJsonElement("[[],[\"0\",\"18446744073709551615\"]]"),
      ),
    )
  }

  @Test
  fun malformedAndOutOfRangeViewNumbersFailInsteadOfCoercing() {
    val cases =
      listOf(
        EdgeCasesModule.readU8() to listOf("256", "-1", "1.5"),
        EdgeCasesModule.readU16() to listOf("65536"),
        EdgeCasesModule.readU32() to listOf("4294967296"),
        EdgeCasesModule.readU64() to listOf("18446744073709551616"),
        EdgeCasesModule.readU128() to
          listOf("-1", "not-a-number", "340282366920938463463374607431768211456"),
        EdgeCasesModule.readU256() to listOf("-1", MAX256 + "0"),
      )
    cases.forEach { (request, values) ->
      values.forEach { assertIs<AptosResult.Failure>(execute(request, listOf(JsonPrimitive(it)))) }
    }
    assertIs<AptosResult.Failure>(
      execute(EdgeCasesModule.readBool(), listOf(JsonPrimitive("TRUE")))
    )
    assertIs<AptosResult.Failure>(
      execute(EdgeCasesModule.readMatrix(), listOf(Json.parseToJsonElement("[[1],\"wrong\"]")))
    )
  }

  @Test
  fun viewReturnCardinalityAndJsonNullAreValidated() {
    assertIs<AptosResult.Failure>(execute(EdgeCasesModule.readU64(), emptyList()))
    assertIs<AptosResult.Failure>(
      execute(EdgeCasesModule.readU64(), listOf(JsonPrimitive("1"), JsonPrimitive("2")))
    )
    assertIs<AptosResult.Success<Unit>>(execute(EdgeCasesModule.readUnit(), emptyList()))
    assertIs<AptosResult.Failure>(
      execute(EdgeCasesModule.readUnit(), listOf(JsonPrimitive("extra")))
    )
    assertIs<AptosResult.Failure>(execute(EdgeCasesModule.readText(), listOf(JsonNull)))
    assertIs<AptosResult.Failure>(execute(EdgeCasesModule.readText(), listOf(JsonPrimitive(123))))
  }

  @Test
  fun viewServiceFailuresAndCancellationRemainDistinctFromDecodeFailures() {
    val error = AptosResult.Failure(AptosError.Serialization("transport sentinel"))
    assertSame(error, immediate { EdgeCasesModule.readU64().execute(EdgeViewService { error }) })
    assertFailsWith<CancellationException> {
      immediate {
        EdgeCasesModule.readU64()
          .execute(EdgeViewService { throw CancellationException("cancelled") })
      }
    }
    val request =
      ViewRequest<Unit>("0x42::test::cancel", emptyList(), emptyList()) {
        throw CancellationException("decoder cancellation")
      }
    assertFailsWith<CancellationException> { execute(request, emptyList()) }
  }

  @Test
  fun signedIntegersUseTwosComplementAndRejectOverflow() {
    val min128 = "-170141183460469231731687303715884105728"
    val min256 = "-57896044618658097711785492504343953926634992332820282019728792003956564819968"
    val min =
      EdgeCasesModule.signed(
        Byte.MIN_VALUE,
        Short.MIN_VALUE,
        Int.MIN_VALUE,
        Long.MIN_VALUE,
        min128,
        min256,
      )
    min.arguments.zip(listOf(1, 2, 4, 8, 16, 32)).forEach { (arg, size) ->
      assertContentEquals(ByteArray(size).also { it[size - 1] = -128 }, arg.toBcs())
    }
    EdgeCasesModule.signed(-1, -1, -1, -1, "-1", "-1")
      .arguments
      .zip(listOf(1, 2, 4, 8, 16, 32))
      .forEach { (arg, size) ->
        assertContentEquals(ByteArray(size) { -1 }, arg.toBcs())
      }
    assertEquals(
      Long.MIN_VALUE,
      success(EdgeCasesModule.readI64(), JsonPrimitive(Long.MIN_VALUE.toString())),
    )
    assertEquals(min128, success(EdgeCasesModule.readI128(), JsonPrimitive(min128)))
    assertEquals(min256, success(EdgeCasesModule.readI256(), JsonPrimitive(min256)))
    assertIs<AptosResult.Failure>(execute(EdgeCasesModule.readI8(), listOf(JsonPrimitive("128"))))
    assertIs<AptosResult.Failure>(
      execute(
        EdgeCasesModule.readI128(),
        listOf(JsonPrimitive("170141183460469231731687303715884105728")),
      )
    )
    assertFailsWith<IllegalArgumentException> {
      EdgeCasesModule.signed(0, 0, 0, 0, min128 + "0", "0")
    }
  }

  @Test
  fun signedMaximaZeroAndEveryWidthOverflowAreChecked() {
    val max128 = "170141183460469231731687303715884105727"
    val max256 = "57896044618658097711785492504343953926634992332820282019728792003956564819967"
    val widths = listOf(1, 2, 4, 8, 16, 32)
    EdgeCasesModule.signed(
        Byte.MAX_VALUE,
        Short.MAX_VALUE,
        Int.MAX_VALUE,
        Long.MAX_VALUE,
        max128,
        max256,
      )
      .arguments
      .zip(widths)
      .forEach { (arg, size) ->
        assertContentEquals(ByteArray(size) { -1 }.also { it[size - 1] = 127 }, arg.toBcs())
      }
    EdgeCasesModule.signed(0, 0, 0, 0, "0", "0").arguments.zip(widths).forEach { (arg, size) ->
      assertContentEquals(ByteArray(size), arg.toBcs())
    }
    val cases =
      listOf(
        EdgeCasesModule.readI8() to listOf("-129", "128"),
        EdgeCasesModule.readI16() to listOf("-32769", "32768"),
        EdgeCasesModule.readI32() to listOf("-2147483649", "2147483648"),
        EdgeCasesModule.readI64() to listOf("-9223372036854775809", "9223372036854775808"),
        EdgeCasesModule.readI128() to
          listOf(
            "-170141183460469231731687303715884105729",
            "170141183460469231731687303715884105728",
          ),
        EdgeCasesModule.readI256() to
          listOf(
            "-57896044618658097711785492504343953926634992332820282019728792003956564819969",
            "57896044618658097711785492504343953926634992332820282019728792003956564819968",
          ),
      )
    cases.forEach { (request, values) ->
      (values + listOf("1.5", "1e3", "")).forEach {
        assertIs<AptosResult.Failure>(execute(request, listOf(JsonPrimitive(it))))
      }
    }
  }

  @Test
  fun typedObjectsPreserveTypeIdentityWithoutEncodingTheResource() {
    val tag = TypeTag.fromString("0x42::edge_cases::Thing")
    val obj = AptosObject(AccountAddress.fromString("0x1"), tag)
    assertContentEquals(
      ByteArray(32).also { it[31] = 1 },
      EdgeCasesModule.objectArg(obj).arguments.single().toBcs(),
    )
    assertContentEquals(
      ByteArray(32).also { it[31] = 1 },
      EdgeCasesModule.genericObject(listOf(tag), obj).arguments.single().toBcs(),
    )
    assertFailsWith<IllegalArgumentException> {
      EdgeCasesModule.objectArg(
        obj.copy(resourceType = TypeTag.fromString("0x42::edge_cases::Wrong"))
      )
    }
    assertEquals(
      obj,
      success(EdgeCasesModule.readObject(), Json.parseToJsonElement("{\"inner\":\"0x1\"}")),
    )
  }

  @Test
  fun nestedOptionsPreserveEveryStateAndRejectMalformedVectors() {
    val states =
      listOf(
        MoveOption.None,
        MoveOption.Some(MoveOption.None),
        MoveOption.Some(MoveOption.Some(7uL)),
      )
    val bytes = listOf(byteArrayOf(0), byteArrayOf(1, 0), byteArrayOf(1, 1, 7) + ByteArray(7))
    states.zip(bytes).forEach { (state, expected) ->
      assertContentEquals(expected, EdgeCasesModule.nestedOption(state).arguments.single().toBcs())
    }
    val wire = listOf("{\"vec\":[]}", "{\"vec\":[{\"vec\":[]}]}", "{\"vec\":[{\"vec\":[\"7\"]}]}")
    states.zip(wire).forEach { (state, raw) ->
      assertEquals(state, success(EdgeCasesModule.readOption(), Json.parseToJsonElement(raw)))
    }
    for (raw in listOf("null", "{}", "{\"vec\":[1,2]}")) assertIs<AptosResult.Failure>(
      execute(EdgeCasesModule.readOption(), listOf(Json.parseToJsonElement(raw)))
    )
  }

  @Test
  fun structuredAndMultipleResultsValidateNestedFieldsAndCardinality() {
    val record =
      Json.parseToJsonElement(
        "{\"count\":\"18446744073709551615\",\"labels\":[\"hello\"],\"choice\":{\"vec\":[7]}}"
      )
    val decoded = success(EdgeCasesModule.readRecord(), record)
    assertEquals(ULong.MAX_VALUE, decoded.count)
    assertEquals(listOf("hello"), decoded.labels)
    assertEquals(MoveOption.Some(7u.toUByte()), decoded.choice)
    val result =
      assertIs<AptosResult.Success<*>>(
          execute(
            EdgeCasesModule.readMultiple(),
            listOf(JsonPrimitive("-1"), record, Json.parseToJsonElement("{\"vec\":[]}")),
          )
        )
        .value
    assertIs<EdgeCasesModule.ReadMultipleResult>(result)
    assertEquals(-1L, result.value0)
    assertEquals(decoded, result.value1)
    assertEquals(MoveOption.None, result.value2)
    assertIs<AptosResult.Failure>(execute(EdgeCasesModule.readMultiple(), listOf(record)))
    assertIs<AptosResult.Failure>(
      execute(EdgeCasesModule.readRecord(), listOf(Json.parseToJsonElement("{\"count\":\"1\"}")))
    )
    assertIs<AptosResult.Success<*>>(
      execute(
        EdgeCasesModule.readEnum(),
        listOf(Json.parseToJsonElement("{\"__variant__\":\"Changed\",\"value\":\"-1\"}")),
      )
    )
    assertIs<AptosResult.Failure>(
      execute(
        EdgeCasesModule.readEnum(),
        listOf(Json.parseToJsonElement("{\"__variant__\":\"Unknown\"}")),
      )
    )
  }

  private fun <T> execute(request: ViewRequest<T>, values: List<JsonElement>): AptosResult<T> =
    immediate {
      request.execute(EdgeViewService { AptosResult.Success(MoveViewResult(values)) })
    }

  private fun <T> success(request: ViewRequest<T>, value: JsonElement): T =
    assertIs<AptosResult.Success<T>>(execute(request, listOf(value))).value

  private fun bcsBytes(bytes: ByteArray): ByteArray {
    require(bytes.size < 128)
    return byteArrayOf(bytes.size.toByte()) + bytes
  }
}

private class EdgeViewService(val respond: () -> AptosResult<MoveViewResult>) : ViewService {
  override suspend fun call(
    function: String,
    typeArguments: List<TypeTag>,
    arguments: List<MoveArgument>,
    ledgerVersion: ULong?,
  ) = respond()

  override suspend fun callRaw(
    function: String,
    typeArguments: List<String>,
    arguments: List<JsonElement>,
    ledgerVersion: ULong?,
  ) = respond()
}

private fun <T> immediate(block: suspend () -> T): T {
  var completed: Result<T>? = null
  block.startCoroutine(
    object : Continuation<T> {
      override val context = EmptyCoroutineContext

      override fun resumeWith(result: Result<T>) {
        completed = result
      }
    }
  )
  return requireNotNull(completed).getOrThrow()
}
