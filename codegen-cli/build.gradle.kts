plugins { id("codegen.kmp-library") }

kotlin {
  val nativeMain by sourceSets.creating { dependsOn(sourceSets.commonMain.get()) }
  listOf("macosArm64Main", "macosX64Main", "iosArm64Main", "iosSimulatorArm64Main").forEach { name ->
    sourceSets.getByName(name).dependsOn(nativeMain)
  }
  val hostTarget = when {
    System.getProperty("os.name") != "Mac OS X" -> null
    System.getProperty("os.arch") == "aarch64" -> "macosArm64"
    else -> "macosX64"
  }
  if (hostTarget != null) {
    (targets.getByName(hostTarget) as org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget).binaries.executable {
      baseName = "codegen"
      entryPoint = "xyz.mcxross.codegen.cli.main"
    }
  }
  sourceSets { commonMain.dependencies {
    implementation(project(":codegen-core"))
    implementation(project(":codegen-network"))
    implementation(project(":codegen-sui"))
    implementation(project(":codegen-aptos"))
  } }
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
  outputs.dir(rootProject.layout.buildDirectory.dir("generated-sample"))
}
