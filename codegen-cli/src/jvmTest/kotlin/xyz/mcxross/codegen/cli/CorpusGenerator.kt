package xyz.mcxross.codegen.cli

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.*
import okio.Path.Companion.toPath
import xyz.mcxross.codegen.aptos.AptosBackend
import xyz.mcxross.codegen.core.*
import xyz.mcxross.codegen.network.KtorRemoteJsonClient
import xyz.mcxross.codegen.sui.SuiBackend

/**
 * Test infrastructure only: production discovery and rendering run unchanged on captured responses.
 */
fun main(args: Array<String>) {
  require(
    args.size in 2..3 &&
      args[1] in setOf("record", "recordMissing", "replay") &&
      args.getOrNull(2) in setOf(null, "swift")
  )
  val swift = args.getOrNull(2) == "swift"
  val fixture = File(args[0], "test-fixtures/corpus")
  val recording = args[1] != "replay"
  val directory = File(fixture, "responses")
  val used = mutableSetOf<String>()
  val transport = if (recording) KtorRemoteJsonClient() else null
  val pretty = Json { prettyPrint = true }
  val remote =
    object : RemoteJsonClient {
      fun response(method: String, url: String, body: String = ""): RemoteJsonResponse {
        check(
          url.startsWith("https://graphql.testnet.sui.io/") ||
            url.startsWith("https://api.testnet.aptoslabs.com/")
        ) {
          "Corpus recording is restricted to testnet: $url"
        }
        val key =
          MessageDigest.getInstance("SHA-256")
            .digest("$method\n$url\n$body".toByteArray())
            .joinToString("") { "%02x".format(it) }
        used += "$key.json"
        val file = File(directory, "$key.json")
        if (recording && (args[1] == "record" || !file.isFile)) {
          val fetched =
            if (method == "GET") transport!!.get(url)
            else RemoteJsonResponse(transport!!.post(url, body))
          directory.mkdirs()
          file.writeText(
            pretty.encodeToString(
              JsonObject.serializer(),
              buildJsonObject {
                put("method", method)
                put("url", url)
                put("request", body)
                put("response", Json.parseToJsonElement(fetched.body))
                put("nextCursor", fetched.nextCursor?.let(::JsonPrimitive) ?: JsonNull)
              },
            ) + "\n"
          )
        }
        check(file.isFile) {
          "Missing recorded response: $method $url ($key); explicitly run recordCorpus to refresh"
        }
        val value = Json.parseToJsonElement(file.readText()).jsonObject
        check(value.getValue("method").jsonPrimitive.content == method)
        check(value.getValue("url").jsonPrimitive.content == url)
        check(value.getValue("request").jsonPrimitive.content == body)
        return RemoteJsonResponse(
          value.getValue("response").toString(),
          value["nextCursor"]?.jsonPrimitive?.contentOrNull,
        )
      }

      override fun get(url: String): RemoteJsonResponse = response("GET", url)

      override fun post(url: String, body: String): String = response("POST", url, body).body
    }
  try {
    val generator =
      CodeGenerator(
        BackendRegistry().apply {
          register(SuiBackend)
          register(AptosBackend)
        },
        remoteJson = remote,
      )
    val config =
      File(fixture, "codegen.json").readText().let { if (swift) withSwiftOutput(it) else it }
    val report = generator.generate(config, fixture.absolutePath.toPath())
    check(report.diagnostics.isEmpty()) { report.diagnostics.joinToString("\n") }
    if (!recording) {
      val repeated = generator.plan(config, fixture.absolutePath.toPath())
      check(report.targets == repeated.targets && repeated.diagnostics.isEmpty()) {
        "Corpus planning was not deterministic"
      }
    }
    check(directory.listFiles()!!.map { it.name }.toSet() == used) {
      "Unused responses in corpus; review and remove obsolete recordings"
    }
    println(
      "Verified ${report.targets.size} targets, ${report.targets.sumOf { it.files.size }} generated modules, ${used.size} recorded requests"
    )
  } finally {
    transport?.close()
  }
}

private fun withSwiftOutput(config: String): String {
  val document = Json.parseToJsonElement(config).jsonObject
  val output = document.getValue("output").jsonObject
  val chains = document.getValue("chains").jsonObject
  val sui = chains.getValue("sui").jsonObject
  val targets = sui.getValue("targets").jsonObject
  val swiftTargets =
    JsonObject(targets.mapValues { (_, target) -> JsonObject(target.jsonObject + ("swift" to JsonObject(emptyMap()))) })
  val swiftOutput =
    output +
      mapOf(
        "directory" to JsonPrimitive("../../build/generated-swift-corpus"),
        "swift" to buildJsonObject { putJsonObject("runtime") { put("path", "../..") } },
      )
  return JsonObject(
      document +
        mapOf(
          "output" to JsonObject(swiftOutput),
          "chains" to JsonObject(chains + ("sui" to JsonObject(sui + ("targets" to swiftTargets)))),
        )
    )
    .toString()
}
