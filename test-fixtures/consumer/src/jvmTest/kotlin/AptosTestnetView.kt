import conformance.aptos.chain.ChainIdModule
import xyz.mcxross.kaptos.Aptos
import xyz.mcxross.kaptos.AptosConfig
import xyz.mcxross.kaptos.model.AptosResult
import xyz.mcxross.kaptos.model.Network

/** Explicit live task; not part of check, and never signs or submits. */
suspend fun main() {
  Aptos(AptosConfig(network = Network.TESTNET)).use { aptos ->
    val result = ChainIdModule._get().execute(aptos.views)
    check(result is AptosResult.Success && result.value == 2u.toUByte()) {
      "Unexpected Aptos testnet chain ID: $result"
    }
    println("PASS: generated 0x1::chain_id::get decoded testnet chain ID 2 through Kaptos")
  }
}
