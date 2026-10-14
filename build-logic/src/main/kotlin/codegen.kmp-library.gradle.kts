@file:OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)

import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
  id("codegen.kmp-base")
  id("maven-publish")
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
  explicitApi()
  abiValidation()
}
