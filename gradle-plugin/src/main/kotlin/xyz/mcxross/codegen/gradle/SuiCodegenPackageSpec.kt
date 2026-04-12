package xyz.mcxross.codegen.gradle

import java.io.Serializable
import javax.inject.Inject
import org.gradle.api.Named
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import xyz.mcxross.codegen.PackageConfig

abstract class SuiCodegenPackageSpec
  @Inject
  constructor(
    private val specName: String,
    objects: ObjectFactory,
  ) : Named {
    public val packageId: Property<String> = objects.property(String::class.java)

    public val path: DirectoryProperty = objects.directoryProperty()

    public val packageName: Property<String> = objects.property(String::class.java)

    public val modules: ListProperty<String> =
      objects.listProperty(String::class.java).convention(emptyList())

    override fun getName(): String = specName

    public fun module(moduleName: String) {
      modules.add(moduleName)
    }

    internal fun toTaskPackageConfig(): TaskPackageConfig =
      TaskPackageConfig(
        packageId = packageId.get(),
        path = path.asFile.get().absolutePath,
        packageName = packageName.orNull?.takeIf { it.isNotBlank() },
        modules = modules.get().filter { it.isNotBlank() },
      )
  }

data class TaskPackageConfig(
  val packageId: String,
  val path: String,
  val packageName: String?,
  val modules: List<String>,
) : Serializable {
  fun toPackageConfig(): PackageConfig =
    PackageConfig(
      packageId = packageId,
      path = path,
      packageName = packageName,
      modules = modules.ifEmpty { null },
    )
}
