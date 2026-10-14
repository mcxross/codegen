package xyz.mcxross.codegen.core

import java.io.IOException
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toPath

class OwnedOutputWriterTest {
  @Test
  fun removesOnlyPreviouslyOwnedStaleFiles() {
    val root = Files.createTempDirectory("codegen-output")
    val writer = OwnedOutputWriter(FileSystem.SYSTEM)
    val id = BackendId("sui")
    val name = TargetName("sample")
    val first =
      TargetPlan(
        id,
        name,
        listOf(GeneratedFile("example/A.kt", "first"), GeneratedFile("example/B.kt", "stale")),
      )
    writer.write(root.toString().toPath(), listOf(first))
    val targetRoot = root.resolve("sui/sample")
    val unrelated = targetRoot.resolve("kotlin/example/Keep.kt")
    Files.writeString(unrelated, "unrelated")

    writer.write(
      root.toString().toPath(),
      listOf(TargetPlan(id, name, listOf(GeneratedFile("example/A.kt", "updated")))),
    )

    assertTrue(targetRoot.resolve("kotlin/example/A.kt").readText() == "updated")
    assertFalse(targetRoot.resolve("kotlin/example/B.kt").exists())
    assertTrue(unrelated.readText() == "unrelated")
  }

  private fun plan(name: String, content: String) =
    TargetPlan(BackendId("sui"), TargetName(name), listOf(GeneratedFile("A.kt", content)))

  @Test
  fun failureDuringLaterTargetRestoresEveryEarlierTarget() {
    val root = Files.createTempDirectory("codegen-rollback").toString().toPath()
    OwnedOutputWriter(FileSystem.SYSTEM)
      .write(root, listOf(plan("first", "old-first"), plan("second", "old-second")))
    var injected = false
    val fs =
      object : ForwardingFileSystem(FileSystem.SYSTEM) {
        override fun atomicMove(source: Path, target: Path) {
          if (
            !injected &&
              source.toString().contains(".codegen-stage-") &&
              target == root / "sui/second/kotlin/A.kt"
          ) {
            injected = true
            throw IOException("injected commit failure")
          }
          super.atomicMove(source, target)
        }
      }
    assertFailsWith<IOException> {
      OwnedOutputWriter(fs)
        .write(root, listOf(plan("first", "new-first"), plan("second", "new-second")))
    }
    assertTrue(injected)
    assertEquals("old-first", FileSystem.SYSTEM.read(root / "sui/first/kotlin/A.kt") { readUtf8() })
    assertEquals(
      "old-second",
      FileSystem.SYSTEM.read(root / "sui/second/kotlin/A.kt") { readUtf8() },
    )
    assertTrue(FileSystem.SYSTEM.list(root / "sui").none { it.name.startsWith(".codegen-") })
  }

  @Test
  fun laterConflictIsDetectedBeforeAnyTargetChanges() {
    val root = Files.createTempDirectory("codegen-conflict").toString().toPath()
    val writer = OwnedOutputWriter(FileSystem.SYSTEM)
    writer.write(root, listOf(plan("first", "old")))
    FileSystem.SYSTEM.createDirectories(root / "sui/second/kotlin")
    FileSystem.SYSTEM.write(root / "sui/second/kotlin/A.kt") { writeUtf8("unowned") }
    assertFailsWith<IllegalArgumentException> {
      writer.write(root, listOf(plan("first", "new"), plan("second", "new")))
    }
    assertEquals("old", FileSystem.SYSTEM.read(root / "sui/first/kotlin/A.kt") { readUtf8() })
    assertEquals("unowned", FileSystem.SYSTEM.read(root / "sui/second/kotlin/A.kt") { readUtf8() })
  }

  @Test
  fun staleSymlinksAndManifestTraversalCannotModifyOutsideFiles() {
    val root = Files.createTempDirectory("codegen-symlink")
    val writer = OwnedOutputWriter(FileSystem.SYSTEM)
    writer.write(root.toString().toPath(), listOf(plan("first", "old")))
    val outside = Files.createTempDirectory("codegen-outside")
    Files.writeString(outside.resolve("A.kt"), "precious")
    val owned = root.resolve("sui/first/kotlin")
    Files.delete(owned.resolve("A.kt"))
    Files.delete(owned)
    Files.createSymbolicLink(owned, outside)
    val empty = TargetPlan(BackendId("sui"), TargetName("first"), emptyList())
    assertFailsWith<IllegalArgumentException> {
      writer.write(root.toString().toPath(), listOf(empty))
    }
    assertFailsWith<IllegalArgumentException> {
      writer.clean(root.toString().toPath(), BackendId("sui"), TargetName("first"))
    }
    assertEquals("precious", outside.resolve("A.kt").readText())
    Files.delete(owned)
    Files.writeString(
      root.resolve("sui/first/.codegen-manifest.json"),
      """{"files":["kotlin/../../escape"]}""",
    )
    assertFailsWith<IllegalArgumentException> {
      writer.write(root.toString().toPath(), listOf(empty))
    }
  }
}
