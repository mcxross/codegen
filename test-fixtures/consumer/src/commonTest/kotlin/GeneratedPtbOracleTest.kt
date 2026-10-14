import kotlin.test.*
import xyz.mcxross.ksui.core.ptb.*

class GeneratedPtbOracleTest {
  @Test
  fun resultsRemainReferencesAcrossGeneratedCalls() {
    val tx = oraclePtb()
    fun call(i: Int) = assertIs<Command.MoveCall>(tx.commands[i]).moveCall
    assertEquals(
      listOf(Argument.NestedResult(0u, 0u), Argument.NestedResult(0u, 1u)),
      call(1).arguments,
    )
    assertEquals(listOf(Argument.Result(1u)), call(2).arguments)
    assertEquals(listOf(Argument.NestedResult(4u, 0u), Argument.Result(2u)), call(5).arguments)
    val vector = assertIs<Command.MakeMoveVec>(tx.commands[11])
    assertEquals(
      listOf(Argument.NestedResult(4u, 0u), Argument.NestedResult(4u, 1u)),
      vector.values,
    )
    assertEquals("sum_boxes", call(12).function)
    assertEquals(listOf(Argument.Result(11u)), call(12).arguments)
    assertEquals("redeem", call(15).function)
    assertEquals(listOf(Argument.Result(14u)), call(15).arguments)
    assertEquals(25, tx.commands.size)
    assertEquals("destroy_none", call(18).function)
    assertEquals(listOf(Argument.Result(19u)), call(20).arguments)
    assertEquals(listOf(Argument.Result(21u)), call(22).arguments)
  }
}
