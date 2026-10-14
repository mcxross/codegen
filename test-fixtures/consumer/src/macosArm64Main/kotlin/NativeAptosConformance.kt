import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath

fun nativeAptosMain(args: Array<String>) = runBlocking {
  require(args.size == 2) { "Expected private key file and new evidence directory" }
  val fs = FileSystem.SYSTEM
  val output = args[1].toPath()
  check(!fs.exists(output)) { "Evidence exists; reconcile saved intents before another submission" }
  fs.createDirectories(output)
  val raw =
    fs.read(args[0].toPath()) { readUtf8() }.trim().removePrefix("ed25519-priv-").removePrefix("0x")
  val bytes = raw.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
  try {
    aptosLiveConformance(bytes, "native") { name, content ->
      fs.write(output / name) { writeUtf8(content + "\n") }
    }
  } finally {
    bytes.fill(0)
  }
}
