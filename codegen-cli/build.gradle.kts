plugins { id("codegen.kmp-library") }

kotlin {
  val nativeMain by sourceSets.creating { dependsOn(sourceSets.commonMain.get()) }
  listOf("macosArm64Main", "macosX64Main", "iosArm64Main", "iosSimulatorArm64Main").forEach { name
    ->
    sourceSets.getByName(name).dependsOn(nativeMain)
  }
  val hostTarget =
    when {
      System.getProperty("os.name") != "Mac OS X" -> null
      System.getProperty("os.arch") == "aarch64" -> "macosArm64"
      else -> "macosX64"
    }
  if (hostTarget != null) {
    (targets.getByName(hostTarget) as org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget)
      .binaries
      .executable {
        baseName = "codegen"
        entryPoint = "xyz.mcxross.codegen.cli.main"
      }
  }
  sourceSets {
    commonMain.dependencies {
      implementation(project(":codegen-core"))
      implementation(project(":codegen-network"))
      implementation(project(":codegen-sui"))
      implementation(project(":codegen-aptos"))
    }
  }
}

val jvmCompilation = kotlin.targets.getByName("jvm").compilations.getByName("main")

tasks.register<JavaExec>("runJvm") {
  group = "application"
  classpath = files(jvmCompilation.output.allOutputs, jvmCompilation.runtimeDependencyFiles)
  mainClass.set("xyz.mcxross.codegen.cli.MainKt")
}

tasks.register<JavaExec>("generateSample") {
  group = "verification"
  classpath = files(jvmCompilation.output.allOutputs, jvmCompilation.runtimeDependencyFiles)
  mainClass.set("xyz.mcxross.codegen.cli.MainKt")
  workingDir = rootProject.projectDir
  args("generate", "--config", "codegen.sample.json")
  inputs.file(rootProject.file("codegen.sample.json"))
  inputs.dir(rootProject.file("test-fixtures/testpkg"))
  inputs.dir(rootProject.file("test-fixtures/aptos"))
  inputs.dir(rootProject.file("test-fixtures/aptos-conformance/abi"))
  outputs.dir(rootProject.layout.buildDirectory.dir("generated-sample"))
}

val jvmTestCompilation = kotlin.targets.getByName("jvm").compilations.getByName("test")

tasks.register<JavaExec>("generateCorpus") {
  group = "verification"
  description =
    "Generates real-package consumers from recorded testnet responses, without network access."
  mustRunAfter("recordCorpus")
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("xyz.mcxross.codegen.cli.CorpusGeneratorKt")
  args(rootProject.projectDir.absolutePath, "replay")
  inputs.dir(rootProject.file("test-fixtures/corpus"))
  outputs.dir(rootProject.layout.buildDirectory.dir("generated-corpus"))
}

tasks.register<JavaExec>("generateSwiftCorpus") {
  group = "verification"
  description = "Generates the recorded corpus with Swift packages for every Sui target, offline."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("xyz.mcxross.codegen.cli.CorpusGeneratorKt")
  args(rootProject.projectDir.absolutePath, "replay", "swift")
  inputs.dir(rootProject.file("test-fixtures/corpus"))
  outputs.dir(rootProject.layout.buildDirectory.dir("generated-swift-corpus"))
}

tasks.register<JavaExec>("recordCorpus") {
  group = "verification"
  description =
    "Explicitly refreshes public testnet ABI recordings; review fixture diffs before accepting."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("xyz.mcxross.codegen.cli.CorpusGeneratorKt")
  args(rootProject.projectDir.absolutePath, "record")
}

tasks.register<JavaExec>("generateDecibelCompatibility") {
  group = "verification"
  description =
    "Assesses every recorded Decibel module and generates all supported modules, offline."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("xyz.mcxross.codegen.cli.DecibelCompatibilityKt")
  args(
    rootProject.projectDir.absolutePath,
    providers.gradleProperty("decibelCompatibilityMode").getOrElse("verify"),
  )
  inputs.dir(rootProject.file("test-fixtures/corpus/decibel"))
  inputs.file(rootProject.file("test-fixtures/corpus/decibel-compatibility.json"))
  inputs.property("mode", providers.gradleProperty("decibelCompatibilityMode").getOrElse("verify"))
  outputs.dir(rootProject.layout.buildDirectory.dir("generated-decibel"))
}

tasks.register<JavaExec>("recordMissingCorpus") {
  group = "verification"
  description = "Records only new testnet fixture requests, preserving existing captured responses."
  classpath = files(jvmTestCompilation.output.allOutputs, jvmTestCompilation.runtimeDependencyFiles)
  mainClass.set("xyz.mcxross.codegen.cli.CorpusGeneratorKt")
  args(rootProject.projectDir.absolutePath, "recordMissing")
}
