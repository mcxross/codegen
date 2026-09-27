package xyz.mcxross.codegen.core

import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path.Companion.toPath

class OwnedOutputWriterTest {
  @Test
  fun removesOnlyPreviouslyOwnedStaleFiles() {
    val root = Files.createTempDirectory("codegen-output")
    val writer = OwnedOutputWriter(FileSystem.SYSTEM)
    val id = BackendId("sui")
    val name = TargetName("sample")
    val first = TargetPlan(id, name, listOf(GeneratedFile("example/A.kt", "first"), GeneratedFile("example/B.kt", "stale")))
    writer.write(root.toString().toPath(), listOf(first))
    val targetRoot = root.resolve("sui/sample")
    val unrelated = targetRoot.resolve("kotlin/example/Keep.kt")
    Files.writeString(unrelated, "unrelated")

    writer.write(root.toString().toPath(), listOf(TargetPlan(id, name, listOf(GeneratedFile("example/A.kt", "updated")))))

    assertTrue(targetRoot.resolve("kotlin/example/A.kt").readText() == "updated")
    assertFalse(targetRoot.resolve("kotlin/example/B.kt").exists())
    assertTrue(unrelated.readText() == "unrelated")
  }
}
