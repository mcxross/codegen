plugins { id("codegen.kmp-library") }

kotlin {
  sourceSets {
    commonMain.dependencies {
      api(project(":codegen-core"))
      implementation(project(":codegen-move"))
    }
  }
}
