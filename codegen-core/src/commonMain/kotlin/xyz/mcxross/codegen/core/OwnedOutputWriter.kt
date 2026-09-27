package xyz.mcxross.codegen.core

import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path

@Serializable
private data class Manifest(val files: List<String>)

internal class OwnedOutputWriter(private val fileSystem: FileSystem) {
  private val json = Json

  fun validateRoots(outputRoot: Path, plans: List<TargetPlan>) {
    val roots = plans.map { outputRoot / backendSegment(it.backendId) / it.targetName.value }
    val canonical = roots.map(::canonicalPath)
    for (left in canonical.indices) for (right in left + 1 until canonical.size) {
      val a = canonical[left].toString().trimEnd('/') + "/"
      val b = canonical[right].toString().trimEnd('/') + "/"
      require(a != b && !a.startsWith(b) && !b.startsWith(a)) { "Overlapping target output roots: ${roots[left]} and ${roots[right]}" }
    }
  }

  fun write(outputRoot: Path, plans: List<TargetPlan>) {
    validateRoots(outputRoot, plans)
    val roots = plans.map { outputRoot / backendSegment(it.backendId) / it.targetName.value }
    plans.zip(roots).forEach { (plan, root) -> checkTarget(root, plan) }
    plans.zip(roots).forEach { (plan, root) -> writeTarget(root, plan) }
  }

  private fun canonicalPath(path: Path): Path {
    var existing = path.normalized()
    val missing = mutableListOf<String>()
    while (!fileSystem.exists(existing)) {
      missing += existing.name
      existing = existing.parent ?: return path.normalized()
    }
    var canonical = fileSystem.canonicalize(existing)
    for (segment in missing.asReversed()) canonical /= segment
    return canonical
  }

  private fun checkTarget(root: Path, plan: TargetPlan) {
    val manifestPath = root / ".codegen-manifest.json"
    val oldFiles = if (fileSystem.exists(manifestPath)) {
      json.decodeFromString<Manifest>(fileSystem.read(manifestPath) { readUtf8() }).files
    } else emptyList()
    require(oldFiles.distinct().size == oldFiles.size) { "Duplicate prior manifest paths: $manifestPath" }
    oldFiles.forEach { require(isSafeRelativePath(it) && it.startsWith("kotlin/")) { "Invalid prior manifest path: $it" } }
    for (path in plan.files.map { "kotlin/${it.relativePath}" }) {
      require(isSafeRelativePath(path)) { "Unsafe generated path: $path" }
      require(path in oldFiles || !fileSystem.exists(root / path)) { "Unowned output file would be overwritten: ${root / path}" }
      checkNoSymlink(root, path)
    }
  }

  private fun checkNoSymlink(root: Path, relativePath: String) {
    var ancestor: Path? = root / relativePath
    while (ancestor != null && ancestor != root.parent) {
      require(fileSystem.metadataOrNull(ancestor)?.symlinkTarget == null) { "Output path contains a symlink: $ancestor" }
      ancestor = ancestor.parent
    }
  }

  /** Removes only files recorded by the selected target's manifest. */
  fun clean(outputRoot: Path, backendId: BackendId, targetName: TargetName): Boolean {
    val root = outputRoot / backendSegment(backendId) / targetName.value
    val manifestPath = root / ".codegen-manifest.json"
    if (!fileSystem.exists(manifestPath)) return false
    checkNoSymlink(root, ".codegen-manifest.json")
    val paths = json.decodeFromString<Manifest>(fileSystem.read(manifestPath) { readUtf8() }).files
    require(paths.distinct().size == paths.size) { "Duplicate prior manifest paths: $manifestPath" }
    paths.forEach { path ->
      require(isSafeRelativePath(path) && path.startsWith("kotlin/")) { "Invalid prior manifest path: $path" }
      checkNoSymlink(root, path)
    }
    paths.forEach { path -> if (fileSystem.exists(root / path)) fileSystem.delete(root / path) }
    fileSystem.delete(manifestPath)
    return true
  }

  private fun writeTarget(root: Path, plan: TargetPlan) {
    val manifestPath = root / ".codegen-manifest.json"
    val oldFiles = if (fileSystem.exists(manifestPath)) {
      json.decodeFromString<Manifest>(fileSystem.read(manifestPath) { readUtf8() }).files
    } else emptyList()
    val newFiles = plan.files.map { "kotlin/${it.relativePath}" }

    val nonce = Random.nextLong().toULong().toString(16)
    val stage = root.parent!! / ".codegen-stage-$nonce"
    val backup = root.parent!! / ".codegen-backup-$nonce"
    val movedNew = mutableListOf<String>()
    val backedUp = mutableListOf<String>()
    try {
      fileSystem.createDirectories(stage)
      plan.files.forEach { file ->
        val relative = "kotlin/${file.relativePath}"
        val destination = stage / relative
        fileSystem.createDirectories(destination.parent!!)
        fileSystem.write(destination) { writeUtf8(file.content) }
      }
      fileSystem.write(stage / ".codegen-manifest.json") {
        writeUtf8(json.encodeToString(Manifest(newFiles.sorted())))
      }
      for (path in oldFiles + if (fileSystem.exists(manifestPath)) listOf(".codegen-manifest.json") else emptyList()) {
        val source = root / path
        if (fileSystem.exists(source)) {
          val destination = backup / path
          fileSystem.createDirectories(destination.parent!!)
          fileSystem.atomicMove(source, destination)
          backedUp += path
        }
      }
      fileSystem.createDirectories(root)
      for (path in newFiles + ".codegen-manifest.json") {
        val destination = root / path
        fileSystem.createDirectories(destination.parent!!)
        fileSystem.atomicMove(stage / path, destination)
        movedNew += path
      }
    } catch (error: Throwable) {
      movedNew.forEach { path -> if (fileSystem.exists(root / path)) fileSystem.delete(root / path) }
      backedUp.forEach { path ->
        val destination = root / path
        fileSystem.createDirectories(destination.parent!!)
        fileSystem.atomicMove(backup / path, destination)
      }
      throw error
    } finally {
      if (fileSystem.exists(stage)) fileSystem.deleteRecursively(stage)
      if (fileSystem.exists(backup)) fileSystem.deleteRecursively(backup)
    }
  }
}
