plugins { id("codegen.kmp-library") }

val generateCodegenVersion by
  tasks.registering(GenerateCodegenVersionTask::class) {
    codegenVersion.set(libs.versions.codegen)
    outputDirectory.set(layout.buildDirectory.dir("generated/version/commonMain/kotlin"))
  }

kotlin {
  val nativeMain by sourceSets.creating { dependsOn(sourceSets.commonMain.get()) }
  listOf("macosArm64Main", "macosX64Main", "iosArm64Main", "iosSimulatorArm64Main").forEach { name
    ->
    sourceSets.getByName(name).dependsOn(nativeMain)
  }
  sourceSets.commonMain { kotlin.srcDir(generateCodegenVersion) }
  sourceSets {
    commonMain.dependencies {
      api(libs.okio)
      api(libs.serialization.json)
    }
  }
}
