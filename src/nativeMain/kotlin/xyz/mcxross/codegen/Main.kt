package xyz.mcxross.codegen

import kotlin.system.exitProcess
import okio.FileSystem
import okio.SYSTEM

fun main(args: Array<String>) {
  val exitCode = Cli(FileSystem.SYSTEM).run(args.toList())
  if (exitCode != 0) exitProcess(exitCode)
}
