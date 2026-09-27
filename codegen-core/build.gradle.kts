plugins { id("codegen.kmp-library") }

val generateCodegenVersion by tasks.registering(GenerateCodegenVersionTask::class) {
  codegenVersion.set(libs.versions.codegen)
  outputDirectory.set(layout.buildDirectory.dir("generated/version/commonMain/kotlin"))
}

kotlin {
  sourceSets.commonMain { kotlin.srcDir(generateCodegenVersion) }
  sourceSets {
    commonMain.dependencies {
      api(libs.okio)
      api(libs.serialization.json)
    }
  }
}
