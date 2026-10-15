pluginManagement {
  includeBuild("build-logic")
  repositories {
    gradlePluginPortal()
    mavenCentral()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    mavenCentral()
    // Ksui snapshots, for testing an unreleased ksui; nothing else resolves from here.
    maven("https://central.sonatype.com/repository/maven-snapshots") {
      mavenContent { snapshotsOnly() }
      content { includeGroup("xyz.mcxross.ksui") }
    }
  }
}

rootProject.name = "codegen"

include(
  ":codegen-core",
  ":codegen-network",
  ":codegen-move",
  ":codegen-sui",
  ":codegen-aptos",
  ":runtime-sui",
  ":runtime-aptos",
  ":codegen-cli",
  ":consumer-fixture",
  ":gradle-plugin",
)

project(":consumer-fixture").projectDir = file("test-fixtures/consumer")
