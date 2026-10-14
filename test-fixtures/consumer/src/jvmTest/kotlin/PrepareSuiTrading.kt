@file:OptIn(ExperimentalUnsignedTypes::class)

import conformance.sui.deepbook.BalanceManagerModule
import conformance.sui.deepbook.OrderInfoModule
import conformance.sui.deepbook.PoolModule
import conformance.sui.framework.CoinModule
import java.io.File
import java.util.Base64
import xyz.mcxross.bcs.Bcs
import xyz.mcxross.codegen.runtime.sui.MoveInput
import xyz.mcxross.ksui.Sui
import xyz.mcxross.ksui.core.model.*
import xyz.mcxross.ksui.core.ptb.*
import xyz.mcxross.ksui.ptb.ptb

const val TRADING_POOL = "0x1c19362ca52b8ffd7a33cee805a67d40f31e6ba303753fd3a4cfdfacea7163a5"
const val QUOTE_TYPE =
  "0xf7152c05930480cd740d7311b5b8b45c6f488e3a53a11c3f74a6fac36a52e0d7::DBUSDC::DBUSDC"
const val DEEP_TYPE =
  "0x36dbef866a1d62bf7328989a10fb2f07d769f4ee587c0de4a0a256e57e0a58a8::deep::DEEP"

suspend fun main(args: Array<String>) {
  require(args.size in 3..4)
  val sender = args[0]
  val operation = args[1]
  val output = File(args[2]).apply { mkdirs() }
  val amount = args.getOrNull(3)?.toULong() ?: 100_000_000uL
  require(amount <= 2_000_000_000uL) { "Test input is capped at two test SUI" }
  val client = Sui(SuiConfig(SuiSettings(network = Network.TESTNET)), makeDefault = false)
  val tx =
    ptb(client) {
      val types = listOf(SUI_TYPE, QUOTE_TYPE)
      if (operation == "quote") {
        PoolModule.poolBookParams(this, types, TRADING_POOL)
        PoolModule.getQuoteQuantityOutInputFee(this, types, TRADING_POOL, amount)
      } else if (operation in setOf("order", "invalid-tick", "invalid-lot", "invalid-cancel")) {
        val manager =
          MoveInput.Value("0x1c30dbcbb8c2c58a511a7083fe8555defd61b30924cbf7d872128e333d8f6159")
        val pool = MoveInput.Value(TRADING_POOL)
        val deposit = builder.splitCoins(Argument.GasCoin, listOf(builder.pure(amount))).single()
        BalanceManagerModule.deposit(this, listOf(SUI_TYPE), manager, MoveInput.Existing(deposit))
        val proof = MoveInput.Existing(BalanceManagerModule.generateProofAsOwner(this, manager))
        val placed =
          PoolModule.placeLimitOrder(
            this,
            types,
            pool,
            manager,
            proof,
            MoveInput.Value(2026093001uL),
            MoveInput.Value(3u.toUByte()),
            MoveInput.Value(0u.toUByte()),
            MoveInput.Value(
              if (operation == "invalid-tick") 1_000_000_000_001uL else 1_000_000_000_000uL
            ),
            MoveInput.Value(if (operation == "invalid-lot") 1_000_000_001uL else 1_000_000_000uL),
            MoveInput.Value(false),
            MoveInput.Value(false),
            MoveInput.Value(ULong.MAX_VALUE),
          )
        val order = OrderInfoModule.orderId(this, MoveInput.Existing(placed))
        val orderInput =
          if (operation == "invalid-cancel") MoveInput.Value(UByteArray(16))
          else MoveInput.Existing(order)
        PoolModule.cancelOrder(this, types, pool, manager, proof, orderInput)
        val returned = BalanceManagerModule.withdrawAll(this, listOf(SUI_TYPE), manager)
        builder.transferObjects(listOf(returned), builder.address(sender))
      } else {
        require(operation in setOf("swap", "slippage", "zero"))
        val coin =
          if (operation == "zero") CoinModule.zero(this, listOf(SUI_TYPE))
          else builder.splitCoins(Argument.GasCoin, listOf(builder.pure(amount))).single()
        val deep = CoinModule.zero(this, listOf(DEEP_TYPE))
        val result =
          PoolModule.swapExactBaseForQuote(
            this,
            types,
            MoveInput.Value(TRADING_POOL),
            MoveInput.Existing(coin),
            MoveInput.Existing(deep),
            MoveInput.Value(if (operation == "slippage") ULong.MAX_VALUE else 1uL),
          )
        // Consume each return independently, including the quote produced by the previous call.
        for (index in 0..2) builder.transferObjects(
          listOf(Argument.NestedResult(result.commandResult, index.toUShort())),
          builder.address(sender),
        )
      }
    }
  val bytes = Bcs.encodeToByteArray<TransactionKind>(TransactionKind.ProgrammableTransaction(tx))
  File(output, "$operation.b64").writeText(Base64.getEncoder().encodeToString(bytes) + "\n")
}
