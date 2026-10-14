plugins { base }

abstract class CheckDependencyBoundariesTask : org.gradle.api.DefaultTask() {
  @get:org.gradle.api.tasks.Input
  abstract val allowed: org.gradle.api.provider.MapProperty<String, List<String>>
  @get:org.gradle.api.tasks.Input
  abstract val actual: org.gradle.api.provider.MapProperty<String, List<String>>

  @org.gradle.api.tasks.TaskAction
  fun checkBoundaries() {
    for ((module, permitted) in allowed.get()) {
      val forbidden = actual.get().getValue(module).toSet() - permitted.toSet()
      check(forbidden.isEmpty()) { "$module has forbidden project dependencies: $forbidden" }
    }
  }
}

group = "xyz.mcxross.codegen"

version = libs.versions.codegen.get()

description = "Kotlin code generation for Move contracts"

val permittedDependencies =
  mapOf(
    "codegen-core" to emptyList(),
    "codegen-network" to listOf("codegen-core"),
    "codegen-move" to listOf("codegen-core"),
    "codegen-sui" to listOf("codegen-core", "codegen-move"),
    "codegen-aptos" to listOf("codegen-core", "codegen-move"),
    "runtime-sui" to emptyList(),
    "runtime-aptos" to emptyList(),
    "codegen-cli" to listOf("codegen-core", "codegen-network", "codegen-sui", "codegen-aptos"),
    "gradle-plugin" to listOf("codegen-core", "codegen-network", "codegen-sui", "codegen-aptos"),
  )

val checkDependencyBoundaries by
  tasks.registering(CheckDependencyBoundariesTask::class) {
    group = "verification"
    description = "Checks the permitted dependency direction between modules."
    allowed.set(permittedDependencies)
  }

gradle.projectsEvaluated {
  val dependenciesByModule =
    permittedDependencies.keys.associateWith { module ->
      project(":$module")
        .configurations
        .filter {
          it.name.endsWith("Implementation") ||
            it.name.endsWith("Api") ||
            it.name in setOf("implementation", "api")
        }
        .flatMap { configuration ->
          configuration.dependencies
            .withType(org.gradle.api.artifacts.ProjectDependency::class.java)
            .map { dependency -> dependency.path.substringAfterLast(':') }
        }
        .distinct()
    }
  checkDependencyBoundaries.configure { actual.set(dependenciesByModule) }
}

tasks.named("check") {
  dependsOn(checkDependencyBoundaries)
  dependsOn(permittedDependencies.keys.map { ":$it:check" })
  dependsOn(":consumer-fixture:check")
}

// A task-local Maven repository for testing the actual published metadata and artifacts.
subprojects {
  plugins.withId("maven-publish") {
    extensions.configure<org.gradle.api.publish.PublishingExtension> {
      repositories {
        maven {
          name = "Conformance"
          url = uri(rootProject.layout.buildDirectory.dir("release-repository"))
        }
      }
    }
  }
}
