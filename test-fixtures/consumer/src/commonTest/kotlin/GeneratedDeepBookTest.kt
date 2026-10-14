import conformance.sui.deepbook.BalanceManagerModule
import kotlin.test.*
import xyz.mcxross.codegen.runtime.sui.MoveParameterSource
import xyz.mcxross.codegen.runtime.sui.MoveType
import xyz.mcxross.ksui.core.model.CallArg
import xyz.mcxross.ksui.core.ptb.Argument
import xyz.mcxross.ksui.core.ptb.Command

class GeneratedDeepBookTest {
  @Test
  fun lifecycleUsesGeneratedTargetsAndComposesResults() {
    val tx = deepBookLifecycle("0x1")
    assertEquals(6, tx.commands.size)
    val create = assertIs<Command.MoveCall>(tx.commands[0]).moveCall
    assertEquals("balance_manager", create.module)
    assertEquals("new", create.function)
    assertEquals(BalanceManagerModule.DEFAULT_PACKAGE, create.pakage.hash.toString())
    assertTrue(create.arguments.isEmpty())
    val deposit = assertIs<Command.MoveCall>(tx.commands[2]).moveCall
    assertEquals("deposit", deposit.function)
    assertEquals(listOf(Argument.Result(0u), Argument.NestedResult(1u, 0u)), deposit.arguments)
    val withdraw = assertIs<Command.MoveCall>(tx.commands[3]).moveCall
    assertEquals("withdraw", withdraw.function)
    val amount = assertIs<Argument.Input>(withdraw.arguments[1])
    assertContentEquals(
      byteArrayOf(64, 66, 15, 0, 0, 0, 0, 0),
      assertIs<CallArg.Pure>(tx.inputs[amount.index.toInt()]).data,
    )
    assertEquals(
      "public_share_object",
      assertIs<Command.MoveCall>(tx.commands[5]).moveCall.function,
    )
    assertEquals(
      listOf(MoveParameterSource.TX_CONTEXT),
      BalanceManagerModule.Functions.new.parameters.map { it.source },
    )
  }

  @Test
  fun upgradedPackageKeepsDefiningTypeInFunctionAbi() {
    val type = assertIs<MoveType.Datatype>(BalanceManagerModule.Functions.new.returns.single())
    assertEquals("0xfb28c4cbc6865bd1c897d26aecbe1f8792d1509a20ffec692c800660cbec6982", type.address)
    assertNotEquals(BalanceManagerModule.DEFAULT_PACKAGE, type.address)
    assertEquals(type.address, BalanceManagerModule.Types.BalanceManager.address)
    // This event was added in a later package version; one package-wide original ID is
    // insufficient.
    assertEquals(
      "0x984757fc7c0e6dd5f15c2c66e881dd6e5aca98b725f3dbd83c445e057ebb790a",
      BalanceManagerModule.Types.BalanceManagerEvent.address,
    )
    assertEquals(
      listOf("id", "owner", "balances", "allow_listed"),
      BalanceManagerModule.Types.BalanceManager.fields.map { it.name },
    )
  }
}
