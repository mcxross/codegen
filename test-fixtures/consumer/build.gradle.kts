plugins { id("codegen.kmp-base") }

kotlin {
  sourceSets {
    commonMain {
      kotlin.srcDir(project(":codegen-cli").tasks.named("generateSample"))
      dependencies {
        implementation(project(":runtime-sui"))
        implementation(project(":runtime-aptos"))
      }
    }
  }
}
