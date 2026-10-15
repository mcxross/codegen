import java.io.File
import java.util.Base64
import xyz.mcxross.bcs.Bcs
import xyz.mcxross.ksui.core.ptb.TransactionKind

fun main(args: Array<String>) {
  require(args.size == 1)
  val out = File(args.single()).apply { mkdirs() }
  val transactions =
    ORACLE_SCENARIOS.associate { "oracle-$it" to oraclePtb(it) } +
      ("deepbook-lifecycle" to deepBookLifecycle("0x1"))
  transactions.forEach { (name, transaction) ->
    val bytes =
      Bcs.encodeToByteArray<TransactionKind>(TransactionKind.ProgrammableTransaction(transaction))
    File(out, "$name.b64").writeText(Base64.getEncoder().encodeToString(bytes) + "\n")
  }
}
