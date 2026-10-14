plugins { id("codegen.kmp-library") }

kotlin {
  sourceSets {
    commonMain.dependencies {
      api(project(":codegen-core"))
      implementation(libs.ktor.client.core)
      implementation(libs.ktor.client.engine.defaults)
      implementation(libs.coroutines.core)
    }
  }
}
