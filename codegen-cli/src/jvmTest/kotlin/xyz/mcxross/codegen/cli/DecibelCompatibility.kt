package xyz.mcxross.codegen.cli

import java.io.File
import kotlinx.serialization.json.*
import okio.Path.Companion.toPath
import xyz.mcxross.codegen.aptos.AptosBackend
import xyz.mcxross.codegen.core.*

/**
 * Full, unmodified module ABIs. Unsupported modules must fail planning without emitting artifacts.
 */
fun main(args: Array<String>) {
  require(args.size == 2 && args[1] in setOf("record", "verify"))
  val root = File(args[0])
  val fixture = File(root, "test-fixtures/corpus")
  val generator = CodeGenerator(BackendRegistry().apply { register(AptosBackend) })
  // This task owns this build directory; stale previously supported modules must not compile.
  File(root, "build/generated-decibel").deleteRecursively()
  val entries = buildJsonArray {
    val files =
      File(fixture, "decibel").listFiles()!!.filter { it.extension == "json" }.sortedBy { it.name }
    check(files.size == 119) { "Review package module inventory changes explicitly" }
    for (file in files) {
      val name = file.nameWithoutExtension
      val abi = Json.parseToJsonElement(file.readText()).jsonObject
      val callable =
        abi.getValue("exposed_functions").jsonArray.count {
          val fn = it.jsonObject
          fn["is_entry"]?.jsonPrimitive?.boolean == true ||
            fn["is_view"]?.jsonPrimitive?.boolean == true
        }
      val config =
        """{"schemaVersion":1,"output":{"directory":"build/generated-decibel","kotlin":{"basePackage":"decibelcompat"}},"chains":{"aptos":{"targets":{"$name":{"input":{"kind":"moduleAbi","path":${JsonPrimitive(file.absolutePath)}}}}}}} """
      val planned = generator.plan(config, root.absolutePath.toPath())
      if (planned.diagnostics.isEmpty()) {
        check(generator.generate(config, root.absolutePath.toPath()).diagnostics.isEmpty())
      } else {
        check(planned.targets.isEmpty()) { "Unsupported module produced a partial target" }
      }
      add(
        buildJsonObject {
          put("module", name)
          put("callableFunctions", callable)
          put("status", if (planned.diagnostics.isEmpty()) "GENERATED" else "UNSUPPORTED")
          put("diagnostics", JsonArray(planned.diagnostics.map { JsonPrimitive(it.message) }))
        }
      )
    }
  }
  val expected = File(fixture, "decibel-compatibility.json")
  if (args[1] == "record")
    expected.writeText(
      Json { prettyPrint = true }.encodeToString(JsonArray.serializer(), entries) + "\n"
    )
  else
    check(Json.parseToJsonElement(expected.readText()) == entries) {
      "Decibel compatibility changed; inspect differences before updating baseline"
    }
  val accepted = entries.count {
    it.jsonObject.getValue("status").jsonPrimitive.content == "GENERATED"
  }
  println(
    "Decibel: $accepted generated modules, ${entries.size-accepted} explicitly unsupported modules"
  )
}
