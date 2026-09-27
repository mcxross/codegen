package xyz.mcxross.codegen.cli

public fun main(args: Array<String>): Unit {
  val code = Cli().run(args.toList())
  if (code != 0) kotlin.system.exitProcess(code)
}
