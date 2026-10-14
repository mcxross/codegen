package xyz.mcxross.codegen.runtime.sui

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import xyz.mcxross.ksui.core.model.CallArg
import xyz.mcxross.ksui.core.ptb.ProgrammableTransactionBuilder
import xyz.mcxross.ksui.core.ptb.PtbDsl

@OptIn(ExperimentalUnsignedTypes::class)
class SuiRuntimeEncodingTest {
  @Test
  fun fixedWidthValuesMatchSuiPureArgumentLayout() {
    val id = MoveType.Datatype("0x2", "object", "ID")
    val optionId = MoveType.Datatype("0x1", "option", "Option", listOf(MoveTypeArgument(false, id)))
    val addressBytes = ByteArray(32).also { it[31] = 0x42 }
    assertContentEquals(addressBytes, pure(id, "0x42"))
    assertContentEquals(byteArrayOf(1) + addressBytes, pure(optionId, "0x42"))
    assertContentEquals(byteArrayOf(0), pure(optionId, null))
    assertContentEquals(
      ByteArray(16) { it.toByte() },
      pure(MoveType.U128, UByteArray(16) { it.toUByte() }),
    )
    assertContentEquals(
      ByteArray(32) { it.toByte() },
      pure(MoveType.U256, UByteArray(32) { it.toUByte() }),
    )
    assertContentEquals(
      byteArrayOf(42) + ByteArray(7),
      pure(MoveType.IndexedTypeParameter(0), 42uL, listOf("u64")),
    )
    assertContentEquals(
      byteArrayOf(2, 1) + ByteArray(7) + byteArrayOf(2) + ByteArray(7),
      pure(MoveType.Vector(MoveType.IndexedTypeParameter(0)), listOf(1uL, 2uL), listOf("u64")),
    )
  }

  @Test
  fun invalidWideIntegerAndUidAreRejectedBeforeBuilding() {
    assertFailsWith<IllegalArgumentException> { pure(MoveType.U128, UByteArray(15)) }
    assertFailsWith<IllegalArgumentException> {
      pure(MoveType.Datatype("0x2", "object", "UID"), "0x42")
    }
  }

  private fun pure(
    type: MoveType,
    value: Any?,
    typeArguments: List<String> = emptyList(),
  ): ByteArray {
    val builder = ProgrammableTransactionBuilder()
    buildMoveCall(
      PtbDsl(builder),
      "0x2",
      MoveFunctionDescriptor(
        "example",
        "call",
        MoveVisibility.PUBLIC,
        true,
        typeArguments.indices.map { "T$it" },
        listOf(MoveParameterDescriptor(null, type)),
        emptyList(),
      ),
      listOf(MoveInput.Value(value)),
      typeArguments,
    )
    return (builder.build().inputs.single() as CallArg.Pure).data
  }
}
