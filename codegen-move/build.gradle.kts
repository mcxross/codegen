plugins { id("codegen.kmp-library") }

kotlin {
  sourceSets { commonMain.dependencies { implementation(project(":codegen-core")) } }
}
