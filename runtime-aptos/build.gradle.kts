plugins { id("codegen.kmp-library") }

kotlin {
  sourceSets {
    commonMain.dependencies {
      api(libs.kaptos)
      api(libs.serialization.json)
    }
  }
}
