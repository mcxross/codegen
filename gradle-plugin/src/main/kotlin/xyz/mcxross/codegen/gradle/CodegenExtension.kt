package xyz.mcxross.codegen.gradle

import javax.inject.Inject
import org.gradle.api.Action
import org.gradle.api.Named
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import xyz.mcxross.codegen.aptos.AptosFunctionKind
import xyz.mcxross.codegen.core.TargetName
import xyz.mcxross.codegen.sui.PrivateFunctionMode
import xyz.mcxross.codegen.sui.SuiDependencies

abstract class CodegenExtension @Inject constructor(objects: ObjectFactory) {
  abstract val basePackage: Property<String>
  val sui: SuiBlock = objects.newInstance(SuiBlock::class.java)
  val aptos: AptosBlock = objects.newInstance(AptosBlock::class.java)

  fun sui(action: Action<SuiBlock>) {
    action.execute(sui)
  }

  fun aptos(action: Action<AptosBlock>) {
    action.execute(aptos)
  }
}

abstract class SuiBlock @Inject constructor(objects: ObjectFactory) {
  val options: SuiTargetOptions = objects.newInstance(SuiTargetOptions::class.java)
  val targets: NamedDomainObjectContainer<SuiTargetSpec> =
    objects.domainObjectContainer(SuiTargetSpec::class.java) { name ->
      objects.newInstance(SuiTargetSpec::class.java, name)
    }
  private val listeners = mutableListOf<(SuiTargetSpec) -> Unit>()

  internal fun onConfigured(listener: (SuiTargetSpec) -> Unit) {
    listeners += listener
  }

  fun target(name: String, action: Action<SuiTargetSpec>) {
    TargetName(name)
    val target = targets.maybeCreate(name)
    action.execute(target)
    listeners.forEach { it(target) }
  }
}

abstract class AptosBlock @Inject constructor(objects: ObjectFactory) {
  val options: AptosTargetOptions = objects.newInstance(AptosTargetOptions::class.java)
  val targets: NamedDomainObjectContainer<AptosTargetSpec> =
    objects.domainObjectContainer(AptosTargetSpec::class.java) { name ->
      objects.newInstance(AptosTargetSpec::class.java, name)
    }
  private val listeners = mutableListOf<(AptosTargetSpec) -> Unit>()

  internal fun onConfigured(listener: (AptosTargetSpec) -> Unit) {
    listeners += listener
  }

  fun target(name: String, action: Action<AptosTargetSpec>) {
    TargetName(name)
    val target = targets.maybeCreate(name)
    action.execute(target)
    listeners.forEach { it(target) }
  }
}

abstract class SuiTargetSpec
@Inject
constructor(private val targetName: String, objects: ObjectFactory) : Named {
  override fun getName(): String = targetName

  abstract val sourceSet: Property<String>
  abstract val packageId: Property<String>
  abstract val packageName: Property<String>
  abstract val modules: ListProperty<String>
  abstract val symbols: MapProperty<String, String>
  val input: SuiInputSpec = objects.newInstance(SuiInputSpec::class.java)
  val options: SuiTargetOptions = objects.newInstance(SuiTargetOptions::class.java)
}

abstract class AptosTargetSpec
@Inject
constructor(private val targetName: String, objects: ObjectFactory) : Named {
  override fun getName(): String = targetName

  abstract val sourceSet: Property<String>
  abstract val symbols: MapProperty<String, String>
  val input: AptosInputSpec = objects.newInstance(AptosInputSpec::class.java)
  val options: AptosTargetOptions = objects.newInstance(AptosTargetOptions::class.java)
}

abstract class SuiInputSpec {
  abstract val kind: Property<String>
  abstract val directory: DirectoryProperty
  abstract val packageId: Property<String>
  abstract val network: Property<String>
  abstract val url: Property<String>

  fun packageSummaries(value: Directory) {
    kind.set("packageSummaries")
    directory.set(value)
  }

  fun exportedSummaries(value: Directory) {
    kind.set("exportedSummaries")
    directory.set(value)
  }

  fun onChainPackage(packageId: String, network: String, url: String? = null) {
    kind.set("onChainPackage")
    this.packageId.set(packageId)
    this.network.set(network)
    if (url != null) this.url.set(url)
  }
}

abstract class AptosInputSpec {
  abstract val kind: Property<String>
  abstract val file: RegularFileProperty
  abstract val directory: DirectoryProperty
  abstract val address: Property<String>
  abstract val module: Property<String>
  abstract val network: Property<String>
  abstract val url: Property<String>

  fun moduleAbi(value: RegularFile) {
    kind.set("moduleAbi")
    file.set(value)
  }

  fun moduleAbiDirectory(value: Directory) {
    kind.set("moduleAbiDirectory")
    directory.set(value)
  }

  fun accountModules(address: String, network: String, url: String? = null) {
    kind.set("accountModules")
    this.address.set(address)
    this.network.set(network)
    if (url != null) this.url.set(url)
  }

  fun onChainModule(address: String, module: String, network: String, url: String? = null) {
    kind.set("onChainModule")
    this.address.set(address)
    this.module.set(module)
    this.network.set(network)
    if (url != null) this.url.set(url)
  }
}

abstract class SuiTargetOptions {
  abstract val privateFunctions: Property<PrivateFunctionMode>
  abstract val dependencies: Property<SuiDependencies>
}

abstract class AptosTargetOptions {
  abstract val functions: SetProperty<AptosFunctionKind>
}
