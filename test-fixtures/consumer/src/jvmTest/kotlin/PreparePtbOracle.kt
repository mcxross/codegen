import java.io.File
import java.util.Base64
import xyz.mcxross.bcs.Bcs
import xyz.mcxross.ksui.core.ptb.TransactionKind

fun main(args: Array<String>) {
  require(args.size == 1)
  val out = File(args.single()).apply { mkdirs() }
  ORACLE_SCENARIOS.forEach { name ->
    val bytes =
      Bcs.encodeToByteArray<TransactionKind>(
        TransactionKind.ProgrammableTransaction(oraclePtb(name))
      )
    File(out, "$name.b64").writeText(Base64.getEncoder().encodeToString(bytes) + "\n")
  }
}
