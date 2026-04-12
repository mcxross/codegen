package xyz.mcxross.codegen.gradle

import javax.inject.Inject
import org.gradle.api.Action
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import xyz.mcxross.codegen.PrivateFunctionMode

abstract class SuiCodegenExtension
  @Inject
  constructor(
    objects: ObjectFactory,
  ) {
    public val basePackage: Property<String> =
      objects.property(String::class.java).convention("generated.sui")

    public val prune: Property<Boolean> =
      objects.property(Boolean::class.java).convention(true)

    public val privateFunctions: Property<PrivateFunctionMode> =
      objects.property(PrivateFunctionMode::class.java).convention(PrivateFunctionMode.ENTRY)

    public val outputDir: DirectoryProperty = objects.directoryProperty()

    public val packages: NamedDomainObjectContainer<SuiCodegenPackageSpec> =
      objects.domainObjectContainer(SuiCodegenPackageSpec::class.java) { name ->
        objects.newInstance(SuiCodegenPackageSpec::class.java, name)
      }

    public fun packages(action: Action<in NamedDomainObjectContainer<SuiCodegenPackageSpec>>) {
      action.execute(packages)
    }

    public fun packageConfig(
      name: String,
      action: Action<in SuiCodegenPackageSpec>,
    ) {
      packages.register(name, action)
    }
  }
