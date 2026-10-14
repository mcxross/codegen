import conformance.aptos.chain.ChainIdModule
import decibelcompat.aptos.adl_tracker.AdlTrackerModule
import decibelcompat.aptos.backstop_liquidator_profit_tracker.BackstopLiquidatorProfitTrackerModule
import decibelcompat.aptos.perp_engine.PerpEngineModule
import decibelcompat.aptos.perp_market.PerpMarketModule
import decibelcompat.aptos.trading_fees_manager.TradingFeesManagerModule
import java.io.File
import kotlinx.serialization.json.*
import xyz.mcxross.codegen.runtime.aptos.*
import xyz.mcxross.codegen.runtime.aptos.MoveOption
import xyz.mcxross.kaptos.Aptos
import xyz.mcxross.kaptos.AptosConfig
import xyz.mcxross.kaptos.model.*
import xyz.mcxross.kaptos.move.MoveArgument
import xyz.mcxross.kaptos.view.*

suspend fun main(args: Array<String>) {
  val out = File(args.single())
  check(!out.exists())
  out.mkdirs()
  val json = Json { prettyPrint = true }
  Aptos(AptosConfig(network = Network.TESTNET)).use { aptos ->
    var raw: List<JsonElement> = emptyList()
    val service =
      object : ViewService {
        override suspend fun call(
          function: String,
          typeArguments: List<TypeTag>,
          arguments: List<MoveArgument>,
          ledgerVersion: ULong?,
        ): AptosResult<MoveViewResult> {
          val result = aptos.views.call(function, typeArguments, arguments, ledgerVersion)
          if (result is AptosResult.Success) raw = result.value.values
          return result
        }

        override suspend fun callRaw(
          function: String,
          typeArguments: List<String>,
          arguments: List<JsonElement>,
          ledgerVersion: ULong?,
        ) = aptos.views.callRaw(function, typeArguments, arguments, ledgerVersion)
      }
    suspend fun <T> get(
      label: String,
      request: ViewRequest<T>,
      assertion: (T, List<JsonElement>) -> Unit,
    ): T {
      val r = request.execute(service)
      check(r is AptosResult.Success) { "$label: $r" }
      assertion(r.value, raw)
      File(out, "$label.json")
        .writeText(json.encodeToString(JsonArray.serializer(), JsonArray(raw)) + "\n")
      return r.value
    }
    get("chain", ChainIdModule._get()) { v, _ -> check(v == 2u.toUByte()) }
    val metadata =
      get("metadata", PerpEngineModule.primaryAssetMetadata()) { v, r ->
        check(
          v.address ==
            AccountAddress.fromString(r.single().jsonObject.getValue("inner").jsonPrimitive.content)
        )
      }
    check(metadata.resourceType == TypeTag.fromString("0x1::fungible_asset::Metadata"))
    get("fee-configuration", TradingFeesManagerModule.viewTradingFeeConfig()) { _, r ->
      check(
        r.single().jsonObject.getValue("__variant__").jsonPrimitive.content in setOf("V1", "V2")
      )
    }
    get("volume-history", TradingFeesManagerModule.viewGlobalVolumeHistory()) { v, r ->
      val history =
        v as TradingFeesManagerModule.Value_volume_tracker_VolumeHistoryView_6929a4cbafa48664.V1
      check(
        history.total_volume_all_time ==
          r.single().jsonObject.getValue("total_volume_all_time").jsonPrimitive.content
      )
      check(history.history.size == r.single().jsonObject.getValue("history").jsonArray.size)
    }
    val markets =
      get("markets", PerpEngineModule.listMarkets()) { v, r ->
        check(
          v.map { it.toString() } ==
            r.single().jsonArray.map {
              AccountAddress.fromString(it.jsonPrimitive.content).toString()
            }
        )
      }
    check(markets.isNotEmpty()) { "Testnet has no markets" }
    val market =
      AptosObject(
        markets.first(),
        TypeTag.fromString("${PerpEngineModule.ADDRESS}::perp_market::PerpMarket"),
      )
    fun decodeOption(v: JsonElement): MoveOption<ULong> {
      val elements = v.jsonObject.getValue("vec").jsonArray
      return if (elements.isEmpty()) MoveOption.None
      else MoveOption.Some(elements.single().jsonPrimitive.content.toULong())
    }
    get("best-bid-ask", PerpMarketModule.getBestBidAndAskPrice(market)) { v, r ->
      check(v.value0 == decodeOption(r[0]) && v.value1 == decodeOption(r[1]))
    }
    get("adl-buckets", AdlTrackerModule.viewAdlBucketSizes(market)) { v, r ->
      check(
        v.value0 == r[0].jsonArray.map { it.jsonPrimitive.content.toULong() } &&
          v.value1 == r[1].jsonArray.map { it.jsonPrimitive.content.toULong() }
      )
    }
    get("realized-pnl", BackstopLiquidatorProfitTrackerModule.viewRealizedPnl(market)) { v, r ->
      check(v == r.single().jsonPrimitive.content.toLong())
    }
    get("market-mode", PerpEngineModule.getMarketMode(market)) { _, r ->
      check(r.single().jsonObject.getValue("__variant__").jsonPrimitive.isString)
    }
    File(out, "report.json")
      .writeText(
        buildJsonObject {
          put("status", "PASS")
          put("chain", "aptos-testnet")
          put("generatedViews", 9)
          put("market", market.address.toString())
          put("metadata", metadata.address.toString())
        }
          .toString() + "\n"
      )
  }
}
