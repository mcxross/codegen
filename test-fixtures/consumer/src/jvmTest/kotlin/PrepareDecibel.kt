import conformance.aptos.chain.ChainIdModule
import conformance.aptos.decibel.UsdcModule
import java.io.File
import kotlinx.serialization.json.*
import xyz.mcxross.codegen.runtime.aptos.ViewRequest
import xyz.mcxross.kaptos.Aptos
import xyz.mcxross.kaptos.AptosConfig
import xyz.mcxross.kaptos.model.*
import xyz.mcxross.kaptos.move.MoveArgument
import xyz.mcxross.kaptos.view.ViewService

/** Uses generated wrappers for every Decibel payload and view. Never reads a key or signs. */
suspend fun main(args: Array<String>) {
  require(args.size in 3..4) { "Expected sender, evidence directory, and snapshot label" }
  val sender = AccountAddress.fromString(args[0])
  val output = File(args[1]).apply { mkdirs() }
  val json = Json { prettyPrint = true }
  val payloads = buildJsonObject {
    for ((name, amount) in
      listOf("positive" to 1_000_000uL, "zero" to 0uL, "excess" to ULong.MAX_VALUE)) {
      val call = UsdcModule.restrictedMint(amount)
      check(call.requiredSigners == 1 && call.typeArguments.isEmpty())
      put(
        name,
        buildJsonObject {
          put("function", call.function)
          put("amount", amount.toString())
          put("requiredSigners", call.requiredSigners)
          put("argumentsHex", JsonArray(call.arguments.map { JsonPrimitive(it.toBcs().hex()) }))
          put("payloadHex", call.payload().toBcs().hex())
        },
      )
    }
  }
  if (args[2] == "before")
    File(output, "payloads.json").writeText(json.encodeToString(JsonObject.serializer(), payloads))
  Aptos(AptosConfig(network = Network.TESTNET)).use { aptos ->
    val pinnedVersion = args.getOrNull(3)?.toULong()
    val service =
      object : ViewService {
        override suspend fun call(
          function: String,
          typeArguments: List<TypeTag>,
          arguments: List<MoveArgument>,
          ledgerVersion: ULong?,
        ) = aptos.views.call(function, typeArguments, arguments, pinnedVersion ?: ledgerVersion)

        override suspend fun callRaw(
          function: String,
          typeArguments: List<String>,
          arguments: List<JsonElement>,
          ledgerVersion: ULong?,
        ) =
          aptos.views.callRaw(
            function,
            typeArguments,
            arguments,
            pinnedVersion ?: ledgerVersion,
          )
      }
    suspend fun <T> get(request: ViewRequest<T>): T =
      when (val result = request.execute(service)) {
        is AptosResult.Success -> result.value
        is AptosResult.Failure -> error("Generated view failed: $result")
      }
    check(get(ChainIdModule._get()) == 2u.toUByte())
    val views = buildJsonObject {
      put("chainId", 2)
      pinnedVersion?.let { put("ledgerVersion", it.toString()) }
      put("sender", args[0])
      put("available", get(UsdcModule.availableRestrictedMintFor(sender)).toString())
      put("canMint", get(UsdcModule.canMint(sender)))
      put("canRestrictedMint", get(UsdcModule.canRestrictedMint(sender)))
      put("publicMinting", get(UsdcModule.isPublicMintingAllowed()))
      put("isAdmin", get(UsdcModule.isAdmin(sender)))
      put("adminCount", get(UsdcModule.getAdminCount()).toString())
      put("mintsRemaining", get(UsdcModule.mintsRemaining()).toString())
      put("reset", get(UsdcModule.restrictedMintDailyResetTimestamp()).toString())
      put("senderReset", get(UsdcModule.restrictedMintDailyResetTimestampFor(sender)).toString())
    }
    File(output, "views-${args[2]}.json")
      .writeText(json.encodeToString(JsonObject.serializer(), views))
    println("PASS: nine generated Decibel views on Aptos testnet")
  }
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
