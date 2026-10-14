package xyz.mcxross.codegen.sui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import xyz.mcxross.codegen.core.PlanningContext
import xyz.mcxross.codegen.move.DatatypeParameter
import xyz.mcxross.codegen.move.ModuleId
import xyz.mcxross.codegen.move.MoveType
import xyz.mcxross.codegen.move.MoveTypeArgument
import xyz.mcxross.codegen.move.MoveVisibility

/** Reads package definitions through Sui GraphQL without depending on the old JSON-RPC API. */
internal object SuiNetworkDiscovery {
  private val json = Json

  fun resolve(
    context: PlanningContext,
    packageId: String,
    network: String?,
    url: String?,
    packageName: String?,
    selectedModules: List<String>?,
  ): ResolvedPackage {
    val address = fullAddress(packageId)
    val endpoint = endpoint(network, url)
    val typeOrigins = mutableMapOf<Pair<String, String>, String>()
    val moduleNames =
      connection(context, endpoint, address, null, "modules", "name", typeOrigins).map {
        it.string("name")
      }
    require(moduleNames.isNotEmpty()) { "Sui package $packageId has no modules" }
    val selected = moduleNames.filter { selectedModules == null || it in selectedModules }
    require(selected.isNotEmpty()) { "No selected Sui modules found in package $packageId" }
    require(selectedModules == null || selectedModules.toSet() == selected.toSet()) {
      "Unknown Sui modules: ${selectedModules.orEmpty().toSet() - selected.toSet()}"
    }
    val modules =
      selected.sorted().map { name ->
        val functions =
          connection(
              context,
              endpoint,
              address,
              name,
              "functions",
              """
        name visibility isEntry typeParameters { constraints }
        parameters { signature } return { signature }
      """,
            )
            .mapIndexed { index, node ->
              node.string("name") to
                FunctionSummary(
                  index.toULong(),
                  null,
                  MoveVisibility.valueOf(node.string("visibility")),
                  node.boolean("isEntry"),
                  false,
                  node.array("typeParameters").map { DatatypeParameter(false, null) },
                  node.array("parameters").map {
                    ParameterSummary(null, parseType(it.jsonObject.getValue("signature")))
                  },
                  node.array("return").map {
                    parseType(it.jsonObject.getValue("signature"))
                  },
                )
            }
            .toMap()
        val structs =
          connection(
              context,
              endpoint,
              address,
              name,
              "structs",
              """
        name typeParameters { isPhantom constraints }
        fields { name type { signature } }
      """,
            )
            .mapIndexed { index, node ->
              node.string("name") to
                StructSummary(
                  index.toULong(),
                  null,
                  node.array("typeParameters").map {
                    DatatypeParameter(it.jsonObject.boolean("isPhantom"), null)
                  },
                  fields(node.array("fields")),
                  typeOrigins[name to node.string("name")]
                    ?: error("Missing Sui type origin for $name::${node.string("name")}"),
                )
            }
            .toMap()
        val enums =
          connection(
              context,
              endpoint,
              address,
              name,
              "enums",
              """
        name typeParameters { isPhantom constraints }
        variants { name fields { name type { signature } } }
      """,
            )
            .mapIndexed { index, node ->
              node.string("name") to
                EnumSummary(
                  index.toULong(),
                  null,
                  node.array("typeParameters").map {
                    DatatypeParameter(it.jsonObject.boolean("isPhantom"), null)
                  },
                  uniqueNames(node.array("variants"))
                    .mapIndexed { variantIndex, variant ->
                      variant.jsonObject.string("name") to
                        VariantSummary(
                          variantIndex.toULong(),
                          null,
                          fields(variant.jsonObject.array("fields")),
                        )
                    }
                    .toMap(),
                  typeOrigins[name to node.string("name")]
                    ?: error("Missing Sui type origin for $name::${node.string("name")}"),
                )
            }
            .toMap()
        ModuleFile(
          packageId,
          true,
          name,
          ModuleSummary(ModuleId(address, name), null, functions, structs, enums),
        )
      }
    val name = packageName ?: packageId
    return ResolvedPackage(
      PackageConfig(packageId, ".", packageName, selectedModules),
      name,
      context.baseDirectory,
      packageId,
      emptyMap(),
      modules,
    )
  }

  private fun uniqueNames(values: JsonArray, allowUnnamed: Boolean = false): JsonArray {
    val names = mutableSetOf<String>()
    values.forEachIndexed { index, value ->
      val raw = value.jsonObject["name"]
      val name =
        if (allowUnnamed && (raw == null || raw == JsonNull)) "field$index"
        else value.jsonObject.string("name")
      require(names.add(name)) { "Duplicate Sui field or variant: $name" }
    }
    return values
  }

  private fun fields(values: JsonArray): FieldsSummary {
    uniqueNames(values, allowUnnamed = true)
    val positional = values.any {
      it.jsonObject["name"] == null || it.jsonObject["name"] == JsonNull
    }
    return FieldsSummary(
      positional,
      values
        .mapIndexed { index, field ->
          val node = field.jsonObject
          (node["name"]?.jsonPrimitive?.contentOrNull ?: "field$index") to
            FieldSummary(
              index.toULong(),
              null,
              parseType(node.getValue("type").jsonObject.getValue("signature")),
            )
        }
        .toMap(),
    )
  }

  private fun connection(
    context: PlanningContext,
    endpoint: String,
    address: String,
    module: String?,
    field: String,
    selection: String,
    typeOrigins: MutableMap<Pair<String, String>, String>? = null,
  ): List<JsonObject> {
    val client =
      requireNotNull(context.remoteJson) { "On-chain Sui input requires a remote JSON client" }
    val query =
      if (module == null) {
        "query(\$id: SuiAddress!, \$after: String) { object(address: \$id) { asMovePackage { address typeOrigins { module struct definingId } $field(first: 50, after: \$after) { nodes { $selection } pageInfo { hasNextPage endCursor } } } } }"
      } else {
        "query(\$id: SuiAddress!, \$module: String!, \$after: String) { object(address: \$id) { asMovePackage { address module(name: \$module) { $field(first: 50, after: \$after) { nodes { $selection } pageInfo { hasNextPage endCursor } } } } } }"
      }
    val collected = mutableListOf<JsonObject>()
    val cursors = mutableSetOf<String>()
    val names = mutableSetOf<String>()
    var cursor: String? = null
    do {
      val variables =
        mutableMapOf<String, JsonElement>(
          "id" to JsonPrimitive(address),
          "after" to (cursor?.let(::JsonPrimitive) ?: JsonNull),
        )
      if (module != null) variables["module"] = JsonPrimitive(module)
      val request =
        JsonObject(mapOf("query" to JsonPrimitive(query), "variables" to JsonObject(variables)))
      val response = json.parseToJsonElement(client.post(endpoint, request.toString())).jsonObject
      val errors = response["errors"] as? JsonArray
      require(errors == null || errors.isEmpty()) { "Sui GraphQL error: $errors" }
      val root =
        response["data"]
          ?.jsonObject
          ?.get("object")
          ?.takeUnless { it == JsonNull }
          ?.jsonObject
          ?.get("asMovePackage")
          ?.takeUnless { it == JsonNull }
          ?.jsonObject ?: error("Sui package $address was not found")
      require(fullAddress(root.string("address")) == address) {
        "Sui GraphQL returned package ${root.string("address")} for requested package $address"
      }
      if (typeOrigins != null) {
        for (value in root.array("typeOrigins")) {
          val origin = value.jsonObject
          val key = origin.string("module") to origin.string("struct")
          val definingAddress = fullAddress(origin.string("definingId"))
          val previous = typeOrigins.put(key, definingAddress)
          require(previous == null || previous == definingAddress) {
            "Conflicting Sui type origins for $key"
          }
        }
      }
      val container =
        if (module == null) root
        else
          root["module"]?.takeUnless { it == JsonNull }?.jsonObject
            ?: error("Sui module $module was not found in $address")
      val page = container.getValue(field).jsonObject
      for (node in page.array("nodes").map { it.jsonObject }) {
        require(names.add(node.string("name"))) {
          "Duplicate Sui $field name: ${node.string("name")}"
        }
        collected += node
      }
      val info = page.getValue("pageInfo").jsonObject
      cursor =
        if (info.boolean("hasNextPage")) {
          val value = info["endCursor"] as? JsonPrimitive
          require(value != null && value.isString && value.content.isNotBlank()) {
            "Missing Sui pagination cursor for $field"
          }
          value.content
        } else null
      require(cursors.size < 4096) { "Sui pagination limit exceeded for $field" }
      require(cursor == null || cursors.add(cursor)) {
        "Sui GraphQL pagination cursor repeated for $field"
      }
    } while (cursor != null)
    return collected
  }

  private fun parseType(value: JsonElement): MoveType {
    val signature = value.jsonObject
    val body = signature.getValue("body")
    val parsed = parseBody(body)
    return when (signature["ref"]?.jsonPrimitive?.contentOrNull) {
      null -> parsed
      "&" -> MoveType.Reference(false, parsed)
      "&mut" -> MoveType.Reference(true, parsed)
      else -> error("Unsupported Sui reference signature: $signature")
    }
  }

  private fun parseBody(value: JsonElement, depth: Int = 0): MoveType {
    require(depth <= 64) { "Sui type complexity limit exceeded" }
    if (value is JsonPrimitive && value.isString)
      return when (value.content) {
        "bool" -> MoveType.Bool
        "u8" -> MoveType.U8
        "u16" -> MoveType.U16
        "u32" -> MoveType.U32
        "u64" -> MoveType.U64
        "u128" -> MoveType.U128
        "u256" -> MoveType.U256
        "address" -> MoveType.Address
        "signer" -> MoveType.Signer
        else -> error("Unsupported Sui GraphQL type: ${value.content}")
      }
    val node = value.jsonObject
    require(node.size == 1) { "Ambiguous Sui type body: $node" }
    node["vector"]?.let {
      return MoveType.Vector(parseBody(it, depth + 1))
    }
    node["typeParameter"]?.let {
      return MoveType.IndexedTypeParameter(it.jsonPrimitive.content.toInt())
    }
    val datatype = node["datatype"]?.jsonObject ?: error("Unsupported Sui GraphQL type: $node")
    return MoveType.Datatype(
      ModuleId(fullAddress(datatype.string("package")), datatype.string("module")),
      datatype.string("type"),
      datatype.array("typeParameters").map { MoveTypeArgument(false, parseBody(it, depth + 1)) },
    )
  }

  private fun fullAddress(value: String): String {
    require(Regex("0x[0-9a-fA-F]{1,64}").matches(value)) { "Invalid Sui package address: $value" }
    return "0x" + value.removePrefix("0x").lowercase().padStart(64, '0')
  }

  private fun endpoint(network: String?, url: String?): String {
    require(network in setOf("mainnet", "testnet", "devnet", "custom")) {
      "Unknown Sui network: $network"
    }
    require(network == "custom" || url == null) { "Custom Sui URL requires network=custom" }
    val selected =
      if (network == "custom") requireNotNull(url) { "custom Sui network requires url" }
      else "https://graphql.$network.sui.io/graphql"
    require(
      selected.startsWith("https://") ||
        selected.startsWith("http://localhost:") ||
        selected.startsWith("http://127.0.0.1:")
    ) {
      "Sui URL must use HTTPS, or HTTP on localhost"
    }
    return selected
  }

  private fun JsonObject.string(name: String): String = getValue(name).jsonPrimitive.content

  private fun JsonObject.boolean(name: String): Boolean = getValue(name).jsonPrimitive.boolean

  private fun JsonObject.array(name: String): JsonArray = getValue(name).jsonArray
}
