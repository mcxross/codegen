import conformance.sui.deepbook.BalanceManagerModule
import java.io.File
import java.util.Base64
import xyz.mcxross.bcs.Bcs
import xyz.mcxross.codegen.runtime.sui.MoveInput
import xyz.mcxross.ksui.Sui
import xyz.mcxross.ksui.core.model.*
import xyz.mcxross.ksui.core.ptb.*
import xyz.mcxross.ksui.ptb.ptb

/** Uses the published SDK resolver with generated wrappers and raw object IDs. */
suspend fun main(args: Array<String>) {
  require(args.size in 4..5) { "Expected sender, manager, operation, output and optional cap ID" }
  val (sender, manager, operation, directory) = args
  val sui = Sui(SuiConfig(SuiSettings(network = Network.TESTNET)), makeDefault = false)
  val tx =
    ptb(sui) {
      when (operation) {
        "read" -> {
          BalanceManagerModule.owner(this, manager)
          BalanceManagerModule.balance(this, listOf(SUI_TYPE), manager)
        }
        "deposit" -> {
          val coin =
            builder.splitCoins(Argument.GasCoin, listOf(builder.pure(SMOKE_AMOUNT))).single()
          BalanceManagerModule.deposit(
            this,
            listOf(SUI_TYPE),
            MoveInput.Value(manager),
            MoveInput.Existing(coin),
          )
        }
        "withdraw",
        "overdraw" -> {
          val coin =
            BalanceManagerModule.withdraw(
              this,
              listOf(SUI_TYPE),
              manager,
              if (operation == "overdraw") SMOKE_AMOUNT + 1uL else SMOKE_AMOUNT,
            )
          builder.transferObjects(listOf(coin), builder.address(sender))
        }
        "mint-cap" -> {
          val cap = BalanceManagerModule.mintTradeCap(this, manager)
          builder.transferObjects(listOf(cap), builder.address(sender))
        }
        "proof" -> BalanceManagerModule.generateProofAsTrader(this, manager, args[4])
        "revoke" -> BalanceManagerModule.revokeTradeCap(this, manager, args[4])
        else -> error("Unknown operation")
      }
    }
  val bytes = Bcs.encodeToByteArray<TransactionKind>(TransactionKind.ProgrammableTransaction(tx))
  File(directory).mkdirs()
  File(directory, "$operation.b64").writeText(Base64.getEncoder().encodeToString(bytes) + "\n")
  println("Resolved generated $operation PTB on Sui testnet")
}
