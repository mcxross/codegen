package xyz.mcxross.codegen.aptos

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import xyz.mcxross.codegen.core.PlanningContext

/** Fetches account modules or one module from Aptos' fullnode REST API. */
internal object AptosNetworkDiscovery {
  private val json = Json

  fun fetch(context: PlanningContext, input: AptosInput): List<String> {
    val client =
      requireNotNull(context.remoteJson) { "On-chain Aptos input requires a remote JSON client" }
    require(input.network != null) { "On-chain Aptos input requires network" }
    val address = canonicalAddress(input.address)
    val base = endpoint(input.network, input.url)
    val path = "$base/accounts/$address/module"
    if (input.kind == "onChainModule") {
      val module = requireNotNull(input.module) { "onChainModule requires module" }
      require(Regex("[A-Za-z_][A-Za-z0-9_]*").matches(module)) {
        "Invalid Aptos module name: $module"
      }
      val body = client.get("$path/$module").body
      validateAddress(body, address, module)
      return listOf(body)
    }
    require(input.module == null) { "accountModules cannot specify module" }
    val modules = mutableListOf<String>()
    val cursors = mutableSetOf<String>()
    val names = mutableSetOf<String>()
    var cursor: String? = null
    do {
      val suffix = if (cursor == null) "?limit=100" else "?limit=100&cursor=${encodeQuery(cursor)}"
      val response = client.get("${path}s$suffix")
      val page =
        json.parseToJsonElement(response.body) as? JsonArray
          ?: throw IllegalArgumentException("Aptos modules response must be a JSON array")
      for (element in page) {
        val body = element.toString()
        val name = validateAddress(body, address)
        require(names.add(name)) { "Duplicate Aptos module: $name" }
        modules += body
      }
      require(cursors.size < 4096) { "Aptos pagination limit exceeded" }
      cursor = response.nextCursor?.takeIf { it.isNotBlank() }
      require(cursor == null || cursors.add(cursor)) { "Aptos modules pagination cursor repeated" }
    } while (cursor != null)
    return modules
  }

  private fun validateAddress(
    body: String,
    expected: String,
    expectedModule: String? = null,
  ): String {
    val root = json.parseToJsonElement(body).jsonObject
    val abi =
      (root["abi"] ?: root) as? JsonObject
        ?: throw IllegalArgumentException("Aptos module response has no ABI")
    val actual = canonicalAddress(abi["address"]?.jsonPrimitive?.content)
    require(actual == expected) { "Aptos ABI address $actual differs from requested $expected" }
    val name = abi["name"]?.jsonPrimitive?.content
    require(name != null && Regex("[A-Za-z_][A-Za-z0-9_]*").matches(name)) {
      "Invalid Aptos module name: $name"
    }
    require(expectedModule == null || name == expectedModule) {
      "Aptos ABI module ${abi["name"]} differs from requested $expectedModule"
    }
    return name
  }

  private fun canonicalAddress(raw: String?): String {
    require(raw != null && Regex("0x[0-9a-fA-F]{1,64}").matches(raw)) {
      "Invalid Aptos address: $raw"
    }
    return "0x" + raw.removePrefix("0x").trimStart('0').ifEmpty { "0" }.lowercase()
  }

  private fun endpoint(network: String, url: String?): String {
    require(network in setOf("mainnet", "testnet", "devnet", "custom")) {
      "Unknown Aptos network: $network"
    }
    require(network == "custom" || url == null) { "Custom Aptos URL requires network=custom" }
    val selected =
      if (network == "custom") requireNotNull(url) { "custom Aptos network requires url" }
      else "https://api.$network.aptoslabs.com/v1"
    require(
      selected.startsWith("https://") ||
        selected.startsWith("http://localhost:") ||
        selected.startsWith("http://127.0.0.1:")
    ) {
      "Aptos URL must use HTTPS, or HTTP on localhost"
    }
    return selected.trimEnd('/')
  }

  private fun encodeQuery(value: String): String = buildString {
    for (byte in value.encodeToByteArray()) {
      val number = byte.toInt() and 0xff
      if (
        number in 65..90 ||
          number in 97..122 ||
          number in 48..57 ||
          number in setOf(45, 46, 95, 126)
      )
        append(number.toChar())
      else {
        append('%')
        append("0123456789ABCDEF"[number ushr 4])
        append("0123456789ABCDEF"[number and 15])
      }
    }
  }
}
