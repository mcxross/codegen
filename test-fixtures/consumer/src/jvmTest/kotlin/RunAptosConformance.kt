import java.io.File

suspend fun main(args: Array<String>) {
  require(args.size == 3)
  val output = File(args[2])
  check(!output.exists()) {
    "Evidence directory exists: reconcile saved intents before any new submissions"
  }
  output.mkdirs()
  val raw = File(args[0]).readText().trim().removePrefix("ed25519-priv-").removePrefix("0x")
  val bytes = raw.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
  try {
    aptosLiveConformance(bytes, args[1]) { name, content ->
      File(output, name).writeText(content + "\n")
    }
  } finally {
    bytes.fill(0)
  }
}
