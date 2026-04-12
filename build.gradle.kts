import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.gradle.api.publish.maven.MavenPublication

plugins {
  kotlin("multiplatform") version "2.3.0"
  kotlin("plugin.serialization") version "2.3.0"
  id("maven-publish")
}

group = "xyz.mcxross.codegen"
version = "0.1.0"
description = "Sui Move smart contract Kotlin code generator core and CLI"

base { archivesName.set("sui-kotlin-codegen") }

kotlin {
  jvmToolchain(17)

  jvm {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    testRuns["test"].executionTask.configure { useJUnitPlatform() }
  }

  val nativeTarget: KotlinNativeTarget =
    when {
      System.getProperty("os.name") == "Mac OS X" && System.getProperty("os.arch") == "aarch64" ->
        macosArm64()
      System.getProperty("os.name") == "Mac OS X" -> macosX64()
      System.getProperty("os.name") == "Linux" -> linuxX64()
      System.getProperty("os.name").startsWith("Windows") -> mingwX64()
      else -> error("Unsupported host platform for Kotlin/Native")
    }

  nativeTarget.binaries {
    executable {
      baseName = "sui-kotlin-codegen"
      entryPoint = "xyz.mcxross.codegen.main"
    }
  }

  sourceSets {
    val nativeMain by creating

    commonMain.dependencies {
      implementation("com.squareup.okio:okio:3.12.0")
      implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    }

    nativeMain.dependsOn(commonMain.get())
    nativeTarget.compilations["main"].defaultSourceSet.dependsOn(nativeMain)

    commonTest.dependencies { implementation(kotlin("test")) }
  }
}

publishing {
  publications.withType<MavenPublication>().configureEach {
    artifactId =
      when (name) {
        "kotlinMultiplatform" -> "sui-kotlin-codegen"
        else -> "sui-kotlin-codegen-$name"
      }

    pom {
      name.set("Sui Kotlin Codegen")
      description.set(project.description)
      url.set("https://github.com/mcxross/sui-kotlin-codegen")
    }
  }
}
