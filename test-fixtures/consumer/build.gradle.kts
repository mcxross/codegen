plugins { id("codegen.kmp-base") }

kotlin {
  (targets.getByName("macosArm64") as org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget)
    .binaries
    .executable("aptosConformance") {
      entryPoint = "nativeAptosMain"
    }
  sourceSets {
    commonMain {
      kotlin.srcDir(project(":codegen-cli").tasks.named("generateSample"))
      kotlin.srcDir(project(":codegen-cli").tasks.named("generateCorpus"))
      kotlin.srcDir(project(":codegen-cli").tasks.named("generateDecibelCompatibility"))
      dependencies {
        implementation(project(":runtime-sui"))
        implementation(project(":runtime-aptos"))
        implementation("xyz.mcxross.ksui:ksui:${libs.versions.ksui.get()}")
      }
    }
  }
}

val jvmTestCompilation = kotlin.targets.getByName("jvm").compilations.getByName("test")

tasks.register<JavaExec>("prepareSuiTestnet") {
  group = "verification"
  description = "Prepares generated DeepBook transaction bytes; never signs or submits."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("PrepareSuiTestnetKt")
  args(
    providers.gradleProperty("testnetSender").getOrElse(""),
    providers
      .gradleProperty("testnetOutput")
      .getOrElse(rootProject.layout.buildDirectory.dir("testnet").get().asFile.absolutePath),
  )
  if (providers.gradleProperty("testnetManager").isPresent) {
    args(
      providers.gradleProperty("testnetManager").get(),
      providers.gradleProperty("testnetSharedVersion").get(),
    )
  }
}

tasks.register<JavaExec>("aptosTestnetView") {
  group = "verification"
  description = "Executes the generated chain_id view through Kaptos on Aptos testnet; no signing."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("AptosTestnetViewKt")
}

tasks.register<JavaExec>("preparePtbOracle") {
  group = "verification"
  description = "Prepares generated PTB conformance payloads; never signs or submits."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("PreparePtbOracleKt")
  args(
    providers
      .gradleProperty("testnetOutput")
      .getOrElse(rootProject.layout.buildDirectory.dir("ptb-oracle").get().asFile.absolutePath)
  )
}

tasks.register<JavaExec>("prepareDecibel") {
  group = "verification"
  description = "Builds Decibel payloads and executes generated views on Aptos testnet; no signing."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("PrepareDecibelKt")
  args(
    providers.gradleProperty("testnetSender").getOrElse(""),
    providers
      .gradleProperty("testnetOutput")
      .getOrElse(rootProject.layout.buildDirectory.dir("decibel").get().asFile.absolutePath),
    providers.gradleProperty("testnetSnapshot").getOrElse("before"),
  )
  if (providers.gradleProperty("testnetLedgerVersion").isPresent)
    args(providers.gradleProperty("testnetLedgerVersion").get())
}

tasks.register<JavaExec>("prepareSuiPersistent") {
  group = "verification"
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("PrepareSuiPersistentKt")
  args(
    providers.gradleProperty("testnetSender").getOrElse(""),
    providers.gradleProperty("testnetManager").getOrElse(""),
    providers.gradleProperty("testnetOperation").getOrElse("read"),
    providers.gradleProperty("testnetOutput").getOrElse(""),
  )
  providers.gradleProperty("testnetCap").orNull?.let { args(it) }
}

tasks.register<JavaExec>("aptosConformance") {
  group = "verification"
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("RunAptosConformanceKt")
  args(
    providers.gradleProperty("testnetKeyFile").getOrElse(""),
    providers.gradleProperty("testnetMode").getOrElse(""),
    providers.gradleProperty("testnetOutput").getOrElse(""),
  )
}

tasks.register<JavaExec>("prepareSuiTrading") {
  group = "verification"
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("PrepareSuiTradingKt")
  args(
    providers.gradleProperty("testnetSender").getOrElse(""),
    providers.gradleProperty("testnetOperation").getOrElse("quote"),
    providers.gradleProperty("testnetOutput").getOrElse(""),
    providers.gradleProperty("testnetAmount").getOrElse("100000000"),
  )
}

val swiftReference = rootProject.layout.buildDirectory.dir("swift-reference")

val prepareSwiftReference by
  tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Writes the Kotlin transaction bytes the generated Swift must reproduce."
    classpath =
      files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
    mainClass.set("PrepareSwiftReferenceKt")
    args(swiftReference.get().asFile.absolutePath)
    outputs.dir(swiftReference)
  }

// Outside check because it needs Swift and SuiKit, which ksui's Swift package provides.
tasks.register<Exec>("verifySwiftSui") {
  group = "verification"
  description = "Builds the generated Swift corpus and compares its transactions with Kotlin."
  dependsOn(prepareSwiftReference, ":codegen-cli:generateSwiftCorpus")
  workingDir = rootProject.projectDir
  environment("CODEGEN_SWIFT_REFERENCE", swiftReference.get().asFile.absolutePath)
  commandLine("swift", "test", "--package-path", "test-fixtures/swift-consumer")
}

tasks.register<JavaExec>("decibelStructuredViews") {
  group = "verification"
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("DecibelStructuredViewsKt")
  args(providers.gradleProperty("testnetOutput").getOrElse(""))
}
