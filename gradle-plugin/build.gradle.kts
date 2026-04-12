import org.gradle.api.publish.maven.MavenPublication
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  kotlin("jvm")
  `java-gradle-plugin`
  `maven-publish`
}

group = rootProject.group
version = rootProject.version
description = "Gradle plugin for generating Kotlin clients from Sui Move package summaries"

base { archivesName.set("sui-kotlin-codegen-gradle-plugin") }

kotlin {
  jvmToolchain(17)
  compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java { withSourcesJar() }

dependencies {
  implementation(project(":"))
  compileOnly("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.0")

  testImplementation(kotlin("test"))
  testImplementation(gradleTestKit())
  testImplementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.0")
}

tasks.test { useJUnitPlatform() }

gradlePlugin {
  plugins {
    create("suiCodegen") {
      id = "xyz.mcxross.codegen"
      implementationClass = "xyz.mcxross.codegen.gradle.SuiCodegenPlugin"
      displayName = "Sui Kotlin Codegen"
      description = project.description
    }
  }
}

publishing {
  publications.withType<MavenPublication>().configureEach {
    if (name == "pluginMaven") {
      artifactId = "sui-kotlin-codegen-gradle-plugin"
    }

    pom {
      name.set("Sui Kotlin Codegen Gradle Plugin")
      description.set(project.description)
      url.set("https://github.com/mcxross/sui-kotlin-codegen")
    }
  }
}
