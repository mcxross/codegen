import conformance.sui.deepbook.BalanceManagerModule
import conformance.sui.framework.TransferModule
import xyz.mcxross.codegen.runtime.sui.MoveInput
import xyz.mcxross.codegen.runtime.sui.MoveType
import xyz.mcxross.ksui.core.model.AccountAddress
import xyz.mcxross.ksui.core.model.ObjectArg
import xyz.mcxross.ksui.core.model.ObjectId
import xyz.mcxross.ksui.core.ptb.*

// Test fixture only. No signing or transport: all Move calls go through generated methods.
const val SMOKE_AMOUNT: ULong = 1_000_000uL
const val SUI_TYPE: String = "0x2::sui::SUI"

fun deepBookLifecycle(sender: String, overdraw: Boolean = false): ProgrammableTransaction {
  val builder = ProgrammableTransactionBuilder()
  val dsl = PtbDsl(builder)
  val manager = MoveInput.Existing(BalanceManagerModule.new(dsl))
  val deposit = builder.splitCoins(Argument.GasCoin, listOf(builder.pure(SMOKE_AMOUNT))).single()
  BalanceManagerModule.deposit(dsl, listOf(SUI_TYPE), manager, MoveInput.Existing(deposit))
  val returned =
    BalanceManagerModule.withdraw(
      dsl,
      listOf(SUI_TYPE),
      manager,
      MoveInput.Value(if (overdraw) SMOKE_AMOUNT + 1uL else SMOKE_AMOUNT),
    )
  builder.transferObjects(listOf(returned), builder.address(sender))
  // The return ABI carries the defining type address; DEFAULT_PACKAGE is the upgraded call target.
  val type = BalanceManagerModule.Functions.new.returns.single() as MoveType.Datatype
  TransferModule.publicShareObject(
    dsl,
    listOf("${type.address}::${type.module}::${type.name}"),
    manager,
  )
  return builder.build()
}

fun deepBookRead(managerId: String, initialSharedVersion: Long): ProgrammableTransaction {
  val builder = ProgrammableTransactionBuilder()
  val dsl = PtbDsl(builder)
  val manager =
    MoveInput.Existing(
      builder.`object`(
        ObjectArg.SharedObject(
          ObjectId(AccountAddress.fromString(managerId)),
          initialSharedVersion,
          false,
        )
      )
    )
  BalanceManagerModule.owner(dsl, manager)
  BalanceManagerModule.balance(dsl, listOf(SUI_TYPE), manager)
  return builder.build()
}
