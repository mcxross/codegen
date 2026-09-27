package xyz.mcxross.codegen.gradle

import java.nio.file.Files
import java.nio.file.Path
import org.gradle.api.DefaultTask
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

/** Checks output allocations without reading unrelated targets' source inputs. */
abstract class ValidateCodegenOutputsTask : DefaultTask() {
  @get:Input abstract val roots: MapProperty<String, String>

  @TaskAction
  fun validate() {
    val canonical = roots.get().mapValues { (_, value) -> canonicalPath(Path.of(value)) }
    val allocations = canonical.entries.toList()
    for (left in allocations.indices) for (right in left + 1 until allocations.size) {
      val a = allocations[left]
      val b = allocations[right]
      check(a.value != b.value && !a.value.startsWith(b.value) && !b.value.startsWith(a.value)) {
        "Overlapping codegen output roots: ${a.key} (${a.value}) and ${b.key} (${b.value})"
      }
    }
  }

  private fun canonicalPath(path: Path): Path {
    var existing = path.toAbsolutePath().normalize()
    val missing = mutableListOf<Path>()
    while (!Files.exists(existing)) {
      missing.add(existing.fileName)
      existing = existing.parent ?: error("Cannot resolve output root: $path")
    }
    var resolved = existing.toRealPath()
    for (segment in missing.asReversed()) resolved = resolved.resolve(segment)
    return resolved.normalize()
  }
}
