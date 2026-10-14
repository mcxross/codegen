@file:OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)

import org.gradle.api.artifacts.VersionCatalogsExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("org.jetbrains.kotlin.jvm")
  `java-gradle-plugin`
  `maven-publish`
}

group = "xyz.mcxross.codegen"

version =
  extensions
    .getByType(VersionCatalogsExtension::class.java)
    .named("libs")
    .findVersion("codegen")
    .get()
    .requiredVersion

kotlin {
  jvmToolchain(17)
  compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
  abiValidation()
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
