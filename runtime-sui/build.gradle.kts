plugins { id("codegen.kmp-library") }

kotlin {
  sourceSets {
    commonMain.dependencies {
      api("xyz.mcxross.ksui:ksui-core:${libs.versions.ksui.get()}")
      api(libs.bcs)
    }
  }
}
