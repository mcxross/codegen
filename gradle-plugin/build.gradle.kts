import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("codegen.jvm-plugin")
}

group = rootProject.group

version = rootProject.version

description = "Gradle plugin for generating Kotlin clients from Move contracts"

base { archivesName.set("codegen-gradle-plugin") }

kotlin {
  jvmToolchain(17)
  compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java { withSourcesJar() }

dependencies {
  implementation(project(":codegen-core"))
  implementation(project(":codegen-network"))
  implementation(project(":codegen-sui"))
  implementation(project(":codegen-aptos"))
  implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")

  testImplementation(kotlin("test"))
  testImplementation(gradleTestKit())
  testImplementation("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
}

tasks.test {
  useJUnitPlatform()
  systemProperty("codegen.kotlinVersion", libs.versions.kotlin.get())
}

gradlePlugin {
  plugins {
    create("codegen") {
      id = "xyz.mcxross.codegen"
      implementationClass = "xyz.mcxross.codegen.gradle.CodegenPlugin"
      displayName = "Move Kotlin Codegen"
      description = project.description
    }
  }
}

publishing {
  publications.withType<MavenPublication>().configureEach {
    if (name == "pluginMaven") {
      artifactId = "codegen-gradle-plugin"
    }

    pom {
      name.set("Move Kotlin Codegen Gradle Plugin")
      description.set(project.description)
      url.set("https://github.com/mcxross/sui-kotlin-codegen")
    }
  }
}
