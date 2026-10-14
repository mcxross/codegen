import java.io.File
import java.util.Base64
import xyz.mcxross.bcs.Bcs
import xyz.mcxross.ksui.core.ptb.ProgrammableTransaction
import xyz.mcxross.ksui.core.ptb.TransactionKind

fun main(args: Array<String>) {
  require(args.size in setOf(2, 4)) {
    "Expected sender, output directory, and optionally manager ID and shared version"
  }
  require(Regex("0x[0-9a-fA-F]{64}").matches(args[0])) { "A full test sender address is required" }
  val output = File(args[1]).apply { mkdirs() }
  fun save(name: String, transaction: ProgrammableTransaction) {
    val bytes =
      Bcs.encodeToByteArray<TransactionKind>(TransactionKind.ProgrammableTransaction(transaction))
    File(output, "$name.b64").writeText(Base64.getEncoder().encodeToString(bytes) + "\n")
  }
  if (args.size == 4) {
    save("read", deepBookRead(args[2], args[3].toLong()))
  } else {
    save("lifecycle", deepBookLifecycle(args[0]))
    save("overdraw", deepBookLifecycle(args[0], overdraw = true))
  }
  println("Prepared generated DeepBook payloads in $output")
}
