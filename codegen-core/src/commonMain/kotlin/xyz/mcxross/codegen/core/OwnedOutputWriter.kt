package xyz.mcxross.codegen.core

import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path

@Serializable private data class Manifest(val files: List<String>)

internal class OwnedOutputWriter(private val fileSystem: FileSystem) {
  private val json = Json

  fun validateRoots(outputRoot: Path, plans: List<TargetPlan>) {
    val roots = plans.map { outputRoot / backendSegment(it.backendId) / it.targetName.value }
    val canonical = roots.map { canonicalizeExisting(fileSystem, it) }
    for (left in canonical.indices) for (right in left + 1 until canonical.size) {
      val a = canonical[left].toString().trimEnd('/') + "/"
      val b = canonical[right].toString().trimEnd('/') + "/"
      require(a != b && !a.startsWith(b) && !b.startsWith(a)) {
        "Overlapping target output roots: ${roots[left]} and ${roots[right]}"
      }
    }
  }

  fun write(outputRoot: Path, plans: List<TargetPlan>) {
    validateRoots(outputRoot, plans)
    val roots = plans.map { outputRoot / backendSegment(it.backendId) / it.targetName.value }
    plans.zip(roots).forEach { (plan, root) -> checkTarget(root, plan) }
    val staged = mutableListOf<StagedTarget>()
    try {
      plans.zip(roots).forEach { (plan, root) ->
        val target = StagedTarget(root, plan)
        staged += target
        target.stage()
      }
      staged.forEach { it.commit() }
    } catch (error: Throwable) {
      // Keep backups if restoration itself fails; never discard the only surviving copy.
      staged.asReversed().forEach { target ->
        try {
          target.rollback()
        } catch (rollbackError: Throwable) {
          error.addSuppressed(rollbackError)
        }
      }
      throw error
    } finally {
      staged.forEach { it.cleanup() }
    }
  }

  private fun checkTarget(root: Path, plan: TargetPlan) {
    val manifestPath = root / ".codegen-manifest.json"
    checkNoSymlink(root, ".codegen-manifest.json")
    val oldFiles =
      if (fileSystem.exists(manifestPath)) {
        json.decodeFromString<Manifest>(fileSystem.read(manifestPath) { readUtf8() }).files
      } else emptyList()
    require(oldFiles.distinct().size == oldFiles.size) {
      "Duplicate prior manifest paths: $manifestPath"
    }
    oldFiles.forEach {
      require(isOwnedPath(it)) { "Invalid prior manifest path: $it" }
    }
    oldFiles.forEach { checkNoSymlink(root, it) }
    require(plan.files.map { it.relativePath }.distinct().size == plan.files.size) {
      "Duplicate generated paths"
    }
    for (path in plan.files.map { it.ownedPath }) {
      require(isSafeRelativePath(path)) { "Unsafe generated path: $path" }
      require(path in oldFiles || !fileSystem.exists(root / path)) {
        "Unowned output file would be overwritten: ${root / path}"
      }
      checkNoSymlink(root, path)
    }
  }

  private fun checkNoSymlink(root: Path, relativePath: String) {
    var ancestor: Path? = root / relativePath
    while (ancestor != null && ancestor != root.parent) {
      require(fileSystem.metadataOrNull(ancestor)?.symlinkTarget == null) {
        "Output path contains a symlink: $ancestor"
      }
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
      require(isOwnedPath(path)) { "Invalid prior manifest path: $path" }
      checkNoSymlink(root, path)
    }
    paths.forEach { path -> if (fileSystem.exists(root / path)) fileSystem.delete(root / path) }
    fileSystem.delete(manifestPath)
    return true
  }

  private inner class StagedTarget(val root: Path, val plan: TargetPlan) {
    private val manifestPath = root / ".codegen-manifest.json"
    private val oldFiles =
      if (fileSystem.exists(manifestPath)) {
        json.decodeFromString<Manifest>(fileSystem.read(manifestPath) { readUtf8() }).files
      } else emptyList()
    private val newFiles = plan.files.map { it.ownedPath }
    private val nonce = Random.nextLong().toULong().toString(16)
    private val stageRoot = root.parent!! / ".codegen-stage-$nonce"
    private val backup = root.parent!! / ".codegen-backup-$nonce"
    private val movedNew = mutableListOf<String>()
    private val backedUp = mutableListOf<String>()
    private var preserveBackup = false

    fun stage() {
      fileSystem.createDirectories(stageRoot)
      plan.files.forEach { file ->
        val destination = stageRoot / file.ownedPath
        fileSystem.createDirectories(destination.parent!!)
        fileSystem.write(destination) { writeUtf8(file.content) }
      }
      fileSystem.write(stageRoot / ".codegen-manifest.json") {
        writeUtf8(json.encodeToString(Manifest(newFiles.sorted())))
      }
    }

    fun commit() {
      for (path in
        oldFiles +
          if (fileSystem.exists(manifestPath)) listOf(".codegen-manifest.json") else emptyList()) {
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
        fileSystem.atomicMove(stageRoot / path, destination)
        movedNew += path
      }
    }

    fun rollback() {
      preserveBackup = true
      movedNew.asReversed().forEach { path ->
        if (fileSystem.exists(root / path)) fileSystem.delete(root / path)
      }
      backedUp.asReversed().forEach { path ->
        val destination = root / path
        fileSystem.createDirectories(destination.parent!!)
        fileSystem.atomicMove(backup / path, destination)
      }
      preserveBackup = false
    }

    fun cleanup() {
      if (fileSystem.exists(stageRoot)) fileSystem.deleteRecursively(stageRoot)
      if (!preserveBackup && fileSystem.exists(backup)) fileSystem.deleteRecursively(backup)
    }
  }
}

private fun isOwnedPath(path: String): Boolean =
  isSafeRelativePath(path) && OutputRoot.entries.any { path.startsWith("${it.directory}/") }

internal fun canonicalizeExisting(fileSystem: FileSystem, path: Path): Path {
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
