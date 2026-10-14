package xyz.mcxross.codegen.gradle

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okio.Path.Companion.toPath
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import xyz.mcxross.codegen.aptos.AptosBackend
import xyz.mcxross.codegen.aptos.AptosConfiguration
import xyz.mcxross.codegen.aptos.AptosInput
import xyz.mcxross.codegen.aptos.AptosKotlinOptions
import xyz.mcxross.codegen.aptos.AptosOptions
import xyz.mcxross.codegen.aptos.AptosTarget
import xyz.mcxross.codegen.core.BackendRegistry
import xyz.mcxross.codegen.core.CodeGenerator
import xyz.mcxross.codegen.core.CodegenDocument
import xyz.mcxross.codegen.core.CodegenSchema
import xyz.mcxross.codegen.core.KotlinOutput
import xyz.mcxross.codegen.core.OutputConfiguration
import xyz.mcxross.codegen.network.KtorRemoteJsonClient
import xyz.mcxross.codegen.sui.SuiBackend
import xyz.mcxross.codegen.sui.SuiConfiguration
import xyz.mcxross.codegen.sui.SuiInput
import xyz.mcxross.codegen.sui.SuiKotlinOptions
import xyz.mcxross.codegen.sui.SuiOptions
import xyz.mcxross.codegen.sui.SuiTarget

@CacheableTask
abstract class GenerateCodegenTargetTask : DefaultTask() {
  @get:Input abstract val backendId: Property<String>
  @get:Input abstract val targetName: Property<String>
  @get:Input abstract val basePackage: Property<String>
  @get:Input abstract val inputKind: Property<String>
  @get:Input abstract val packageId: Property<String>
  @get:Input @get:Optional abstract val inputPackageId: Property<String>
  @get:Input @get:Optional abstract val inputAddress: Property<String>
  @get:Input @get:Optional abstract val inputModule: Property<String>
  @get:Input @get:Optional abstract val inputNetwork: Property<String>
  @get:Input @get:Optional abstract val inputUrl: Property<String>
  @get:Input @get:Optional abstract val packageName: Property<String>
  @get:Input @get:Optional abstract val modules: ListProperty<String>
  @get:Input abstract val symbols: MapProperty<String, String>
  @get:Input abstract val optionsJson: Property<String>
  @get:Internal abstract val inputPath: Property<String>
  @get:Internal abstract val baseDirectory: DirectoryProperty
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val semanticInputs: ConfigurableFileCollection
  @get:OutputDirectory abstract val outputRoot: DirectoryProperty

  @TaskAction
  fun generate() {
    val json = Json { encodeDefaults = true }
    val name = targetName.get()
    val backend = backendId.get()
    val chain =
      when (backend) {
        "sui" -> {
          val options = json.decodeFromString<SuiOptions>(optionsJson.get())
          json
            .encodeToJsonElement(
              SuiConfiguration.serializer(),
              SuiConfiguration(
                targets =
                  mapOf(
                    name to
                      SuiTarget(
                        SuiInput(
                          inputKind.get(),
                          inputPath.orNull?.takeIf(String::isNotBlank),
                          inputPackageId.orNull,
                          inputNetwork.orNull,
                          inputUrl.orNull,
                        ),
                        packageId.get().takeIf { it.isNotEmpty() },
                        packageName.orNull,
                        modules.orNull?.takeIf { it.isNotEmpty() },
                        options,
                        SuiKotlinOptions(symbols.get()),
                      )
                  )
              ),
            )
            .jsonObject
        }
        "aptos" -> {
          val options = json.decodeFromString<AptosOptions>(optionsJson.get())
          json
            .encodeToJsonElement(
              AptosConfiguration.serializer(),
              AptosConfiguration(
                targets =
                  mapOf(
                    name to
                      AptosTarget(
                        AptosInput(
                          inputKind.get(),
                          inputPath.orNull?.takeIf(String::isNotBlank),
                          inputAddress.orNull,
                          inputModule.orNull,
                          inputNetwork.orNull,
                          inputUrl.orNull,
                        ),
                        options,
                        AptosKotlinOptions(symbols.get()),
                      )
                  )
              ),
            )
            .jsonObject
        }
        else -> error("Unknown built-in backend: $backend")
      }
    val parent = outputRoot.get().asFile.parentFile.parentFile
    val document =
      CodegenDocument(
        CodegenSchema.currentVersion,
        OutputConfiguration(parent.absolutePath, KotlinOutput(basePackage.get())),
        mapOf(backend to chain),
      )
    val registry =
      BackendRegistry().apply {
        register(SuiBackend)
        register(AptosBackend)
      }
    val network = inputKind.get() in setOf("onChainPackage", "accountModules", "onChainModule")
    val client = if (network) KtorRemoteJsonClient() else null
    val report =
      try {
        CodeGenerator(registry, remoteJson = client)
          .generate(
            json.encodeToString(document),
            baseDirectory.get().asFile.absolutePath.toPath(),
          )
      } finally {
        client?.close()
      }
    require(report.diagnostics.isEmpty()) { report.diagnostics.joinToString("\n") { it.message } }
  }
}
