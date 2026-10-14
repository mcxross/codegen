package xyz.mcxross.codegen.runtime.sui

import kotlin.test.*
import xyz.mcxross.ksui.core.model.CallArg
import xyz.mcxross.ksui.core.ptb.Argument
import xyz.mcxross.ksui.core.ptb.Command
import xyz.mcxross.ksui.core.ptb.ProgrammableTransactionBuilder
import xyz.mcxross.ksui.core.ptb.PtbDsl

/** Expected bytes here follow the BCS layout directly, independently of the runtime encoder. */
@OptIn(ExperimentalUnsignedTypes::class)
class SuiConformanceEncodingTest {
  @Test
  fun unsignedBoundariesHaveExactWidthsAndLittleEndianOrder() {
    val cases =
      listOf(
        Triple(MoveType.U8, UByte.MAX_VALUE, 1),
        Triple(MoveType.U16, UShort.MAX_VALUE, 2),
        Triple(MoveType.U32, UInt.MAX_VALUE, 4),
        Triple(MoveType.U64, ULong.MAX_VALUE, 8),
        Triple(MoveType.U128, UByteArray(16) { 255u }, 16),
        Triple(MoveType.U256, UByteArray(32) { 255u }, 32),
      )
    cases.forEach { (type, value, width) ->
      assertContentEquals(ByteArray(width) { -1 }, pure(type, value))
    }
    assertContentEquals(
      byteArrayOf(8, 7, 6, 5, 4, 3, 2, 1),
      pure(MoveType.U64, 0x0102030405060708uL),
    )
    assertContentEquals(ByteArray(8), pure(MoveType.U64, 0uL))
    assertContentEquals(byteArrayOf(0), pure(MoveType.Bool, false))
    assertContentEquals(byteArrayOf(1), pure(MoveType.Bool, true))
  }

  @Test
  fun vectorsCrossUleb128LengthBoundaries() {
    val prefixes =
      mapOf(
        0 to byteArrayOf(0),
        1 to byteArrayOf(1),
        127 to byteArrayOf(127),
        128 to byteArrayOf(-128, 1),
        16383 to byteArrayOf(-1, 127),
        16384 to byteArrayOf(-128, -128, 1),
      )
    prefixes.forEach { (length, prefix) ->
      assertContentEquals(
        prefix + ByteArray(length) { 42 },
        pure(MoveType.Vector(MoveType.U8), List(length) { 42u.toUByte() }),
      )
    }
    assertContentEquals(
      byteArrayOf(2, 0, 2, 1, 2),
      pure(
        MoveType.Vector(MoveType.Vector(MoveType.U8)),
        listOf(emptyList<UByte>(), listOf(1u.toUByte(), 2u.toUByte())),
      ),
    )
  }

  @Test
  fun optionsPreserveEmptyValuesAndGenericSubstitution() {
    val option =
      MoveType.Datatype(
        "0x1",
        "option",
        "Option",
        listOf(MoveTypeArgument(false, MoveType.Vector(MoveType.IndexedTypeParameter(0)))),
      )
    assertContentEquals(byteArrayOf(0), pure(option, null, listOf("u16")))
    assertContentEquals(byteArrayOf(1, 0), pure(option, emptyList<UShort>(), listOf("u16")))
    assertContentEquals(
      byteArrayOf(1, 1, 2, 1),
      pure(option, listOf(258u.toUShort()), listOf("u16")),
    )
  }

  @Test
  fun explicitNestedOptionsHaveDistinctBytes() {
    fun option(type: MoveType) =
      MoveType.Datatype("0x1", "option", "Option", listOf(MoveTypeArgument(false, type)))
    val type = option(option(MoveType.U64))
    assertContentEquals(byteArrayOf(0), pure(type, MoveOption.None))
    assertContentEquals(byteArrayOf(1, 0), pure(type, MoveOption.Some(MoveOption.None)))
    assertContentEquals(
      byteArrayOf(1, 1, 7) + ByteArray(7),
      pure(type, MoveOption.Some(MoveOption.Some(7uL))),
    )
    assertFailsWith<IllegalArgumentException> { pure(type, null) }
  }

  @Test
  fun stringsUseUtf8BytesAndAsciiRejectsNonAscii() {
    val string = MoveType.Datatype("0x1", "string", "String")
    val ascii = MoveType.Datatype("0x1", "ascii", "String")
    assertContentEquals(byteArrayOf(5, 0x41, -16, -97, -104, -128), pure(string, "A😀"))
    assertContentEquals(byteArrayOf(0), pure(string, ""))
    assertContentEquals(byteArrayOf(1, 127), pure(ascii, "\u007f"))
    assertFailsWith<IllegalArgumentException> { pure(ascii, "é") }
  }

  @Test
  fun addressesAndIdsUseFixedBytesWithoutVectorPrefix() {
    val expected = ByteArray(32).also { it[31] = 1 }
    assertContentEquals(expected, pure(MoveType.Address, "0x1"))
    assertContentEquals(expected, pure(MoveType.Datatype("0x2", "object", "ID"), "0x01"))
  }

  @Test
  fun existingArgumentsAndContextOmissionPreserveCommandPositions() {
    val builder = ProgrammableTransactionBuilder()
    val descriptor =
      descriptor(
        listOf(
          MoveParameterDescriptor("value", MoveType.U64),
          MoveParameterDescriptor(
            "ctx",
            MoveType.Datatype("0x2", "tx_context", "TxContext"),
            MoveParameterSource.TX_CONTEXT,
          ),
        )
      )
    val prior = builder.splitCoins(Argument.GasCoin, listOf(builder.pure(1uL))).single()
    buildMoveCall(PtbDsl(builder), "0x42", descriptor, listOf(MoveInput.Existing(prior)))
    val call = assertIs<Command.MoveCall>(builder.build().commands[1]).moveCall
    assertEquals(listOf(prior), call.arguments)
  }

  @Test
  fun invalidWidthsTypeArityAndInputArityFailLocally() {
    listOf(0, 15, 17, 32).forEach { width ->
      assertFailsWith<IllegalArgumentException> { pure(MoveType.U128, UByteArray(width)) }
    }
    listOf(0, 16, 31, 33).forEach { width ->
      assertFailsWith<IllegalArgumentException> { pure(MoveType.U256, UByteArray(width)) }
    }
    assertFailsWith<IllegalArgumentException> { pure(MoveType.U128, ByteArray(16)) }
    val dsl = PtbDsl(ProgrammableTransactionBuilder())
    assertFailsWith<IllegalArgumentException> {
      buildMoveCall(dsl, "0x42", descriptor(emptyList()), emptyList(), listOf("u8"))
    }
    assertFailsWith<IllegalArgumentException> {
      buildMoveCall(dsl, "0x42", descriptor(emptyList()), listOf(MoveInput.Value(1uL)))
    }
    assertFailsWith<IllegalStateException> {
      buildMoveCall(
        dsl,
        "0x42",
        descriptor(listOf(MoveParameterDescriptor(null, MoveType.U64))),
        emptyList(),
      )
    }
  }

  private fun descriptor(
    parameters: List<MoveParameterDescriptor>,
    generics: List<String> = emptyList(),
  ) =
    MoveFunctionDescriptor(
      "test",
      "call",
      MoveVisibility.PUBLIC,
      true,
      generics,
      parameters,
      emptyList(),
    )

  private fun pure(
    type: MoveType,
    value: Any?,
    typeArguments: List<String> = emptyList(),
  ): ByteArray {
    val builder = ProgrammableTransactionBuilder()
    buildMoveCall(
      PtbDsl(builder),
      "0x42",
      descriptor(
        listOf(MoveParameterDescriptor(null, type)),
        typeArguments.indices.map { "T$it" },
      ),
      listOf(MoveInput.Value(value)),
      typeArguments,
    )
    return assertIs<CallArg.Pure>(builder.build().inputs.single()).data
  }
}
