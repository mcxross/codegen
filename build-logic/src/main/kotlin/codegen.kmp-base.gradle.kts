import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("org.jetbrains.kotlin.multiplatform")
  id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
  jvmToolchain(17)
  jvm {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    testRuns["test"].executionTask.configure { useJUnitPlatform() }
  }
  macosArm64()
  // Ksui 3.0.0 publishes Apple Silicon macOS, not Intel macOS.
  if (project.name !in setOf("runtime-sui", "consumer-fixture")) macosX64()
  iosArm64()
  iosSimulatorArm64()
  sourceSets {
    commonTest.dependencies { implementation(kotlin("test")) }
  }
}
