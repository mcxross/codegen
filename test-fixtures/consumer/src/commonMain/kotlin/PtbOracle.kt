@file:OptIn(ExperimentalUnsignedTypes::class)

import conformance.sui.ptb_oracle.CodegenPtbModule as Oracle
import conformance.sui.stdlib.OptionModule
import xyz.mcxross.codegen.runtime.sui.MoveInput
import xyz.mcxross.codegen.runtime.sui.MoveOption
import xyz.mcxross.ksui.core.ptb.*

const val ORACLE_NONCE: ULong = 2026092801uL

/** Each successful value is checked in Move before an event can be emitted. */
fun oraclePtb(scenario: String = "positive"): ProgrammableTransaction {
  val b = ProgrammableTransactionBuilder()
  val d = PtbDsl(b)
  fun existing(arg: Argument) = MoveInput.Existing(arg)
  fun value(n: ULong) = MoveInput.Value(n)
  when (scenario) {
    "positive" -> {
      val pair = Oracle.values(d, value(20uL))
      val sum =
        Oracle.add(
          d,
          existing(Argument.NestedResult(pair.commandResult, 0u)),
          existing(Argument.NestedResult(pair.commandResult, 1u)),
        )
      val generic = Oracle.identity(d, listOf("u64"), existing(sum))
      Oracle.check(d, existing(generic), value(41uL))
      val boxes = Oracle.boxes(d)
      val first = Argument.NestedResult(boxes.commandResult, 0u)
      val second = Argument.NestedResult(boxes.commandResult, 1u)
      val changed = Oracle.increment(d, existing(first), existing(generic))
      Oracle.check(d, existing(changed), value(48uL))
      repeat(2) { Oracle.check(d, existing(Oracle.read(d, existing(first))), value(48uL)) }
      val vector = b.makeMoveVec(null, listOf(first, second))
      val total = Oracle.sumBoxes(d, existing(vector))
      Oracle.check(d, existing(total), value(59uL))
      val ticket = Oracle.ticket(d, existing(total))
      val redeemed = Oracle.redeem(d, existing(ticket))
      Oracle.check(d, existing(redeemed), value(59uL))
      // Pure vector encoding at a ULEB128 boundary, including an empty inner vector.
      val nested = listOf(emptyList(), List(128) { it.toULong() }, listOf(ULong.MAX_VALUE))
      Oracle.checkNested(d, MoveInput.Value(nested), MoveInput.Value(nested))
      val nestedOptionType = listOf("0x1::option::Option<u64>")
      OptionModule.destroyNone(d, nestedOptionType, MoveOption.None)
      val someNone = OptionModule.destroySome(d, nestedOptionType, MoveOption.Some(MoveOption.None))
      OptionModule.destroyNone(d, listOf("u64"), existing(someNone))
      val someSome =
        OptionModule.destroySome(d, nestedOptionType, MoveOption.Some(MoveOption.Some(7uL)))
      val seven = OptionModule.destroySome(d, listOf("u64"), existing(someSome))
      Oracle.check(d, existing(seven), value(7uL))
      Oracle.emitVerified(d, value(ORACLE_NONCE), existing(redeemed))
    }
    "encodings" -> {
      val values: List<Pair<String, Any>> =
        listOf(
          "bool" to true,
          "u8" to UByte.MAX_VALUE,
          "u16" to UShort.MAX_VALUE,
          "u32" to UInt.MAX_VALUE,
          "u64" to ULong.MAX_VALUE,
          "u128" to UByteArray(16) { it.toUByte() },
          "u256" to UByteArray(32) { it.toUByte() },
          "address" to "0x42",
          "0x1::string::String" to "Ω🙂\u0000",
          "0x1::ascii::String" to "\u0000~",
          "vector<u8>" to List(128) { it.toUByte() },
          "vector<vector<u64>>" to listOf(emptyList(), listOf(0uL, ULong.MAX_VALUE)),
        )
      values.forEach { (type, input) -> Oracle.identity(d, listOf(type), MoveInput.Value(input)) }
      Oracle.emitVerified(d, value(2026093002uL), value(7uL))
    }
    "nested-index" -> {
      val pair = Oracle.values(d, value(1uL))
      Oracle.check(d, existing(Argument.NestedResult(pair.commandResult, 2u)), value(1uL))
    }
    "ambiguous-result" -> Oracle.check(d, existing(Oracle.values(d, value(1uL))), value(1uL))
    "use-after-move" -> {
      val box = Oracle.newBox(d, value(7uL))
      Oracle.consume(d, existing(box))
      Oracle.read(d, existing(box))
    }
    "unused-ticket" -> Oracle.ticket(d, value(1uL))
    "forward-reference" -> Oracle.check(d, existing(Argument.Result(1u)), value(1uL))
    "wrong-type" -> Oracle.check(d, existing(Oracle.newBox(d, value(1uL))), value(1uL))
    "assertion" -> Oracle.check(d, value(1uL), value(2uL))
    "overflow" -> Oracle.add(d, value(ULong.MAX_VALUE), value(1uL))
    else -> error("Unknown scenario $scenario")
  }
  return b.build()
}

val ORACLE_SCENARIOS =
  listOf(
    "positive",
    "encodings",
    "nested-index",
    "ambiguous-result",
    "use-after-move",
    "unused-ticket",
    "forward-reference",
    "wrong-type",
    "assertion",
    "overflow",
  )
